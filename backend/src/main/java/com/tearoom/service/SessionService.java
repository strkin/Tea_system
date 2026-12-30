package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.Dates;
import com.tearoom.common.LoginUser;
import com.tearoom.entity.*;
import com.tearoom.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SessionService {
    private final UsageSessionMapper sessionMapper;
    private final BookingMapper bookingMapper;
    private final BookingSlotMapper slotMapper;
    private final RoomMapper roomMapper;
    private final MemberMapper memberMapper;
    private final SessionEventMapper eventMapper;
    private final BillMapper billMapper;
    private final BillingSegmentMapper segmentMapper;
    private final BillingService billingService;
    private final WalletService walletService;
    private final SeatLockService seatLockService;
    private final NotificationService notificationService;
    private final CouponService couponService;
    private final OperationLogService logService;
    private final StoreStatusService storeStatusService;

    // ---------- 核销开台 ----------
    @Transactional
    public UsageSession checkin(Long bookingId, LocalDateTime checkinTime, LoginUser user) {
        storeStatusService.requireOpen();
        Booking b = bookingMapper.selectById(bookingId);
        if (b == null) throw new BizException("订厢单不存在");
        if (user.isCustomer() && !Objects.equals(b.getMemberId(), user.memberId())) throw new BizException("无权操作他人订单");
        if (b.getStatus() != 1) throw new BizException(b.getStatus() == 0 ? "订单尚未支付，无法核销" : "当前订单状态不允许核销");
        Long exist = sessionMapper.selectCount(new LambdaQueryWrapper<UsageSession>().eq(UsageSession::getBookingId, bookingId));
        if (exist > 0) throw new BizException("该订厢单已核销开台");
        Room room = roomMapper.selectById(b.getRoomId());
        if (room == null) throw new BizException("包厢不存在");
        if (room.getStatus() == 3) throw new BizException("包厢维护中，无法开台");
        LocalDateTime start = checkinTime == null ? LocalDateTime.now() : checkinTime;
        int bookedMinutes = Dates.minutesBetween(b.getStartTime(), b.getEndTime());
        UsageSession s = new UsageSession();
        s.setSessionNo("S" + System.currentTimeMillis() + ThreadLocalRandom.current().nextInt(100, 999));
        s.setBookingId(b.getId());
        s.setRoomId(b.getRoomId());
        s.setMemberId(b.getMemberId());
        s.setCheckinTime(start);
        s.setBillingStartTime(start);
        s.setExpectedReleaseTime(start.plusMinutes(bookedMinutes));
        s.setStatus(1);
        s.setTransferMinutes(0);
        s.setTransferAmount(BigDecimal.ZERO);
        s.setCreatedAt(LocalDateTime.now());
        s.setUpdatedAt(LocalDateTime.now());
        sessionMapper.insert(s);
        b.setStatus(2);
        b.setUpdatedAt(LocalDateTime.now());
        bookingMapper.updateById(b);
        room.setStatus(2);
        roomMapper.updateById(room);
        event(s.getId(), "CHECKIN", start, null, room.getId(), operatorId(user), "核销开台，计时开始");
        UsageSession saved = enrich(sessionMapper.selectById(s.getId()));
        notificationService.notifyMember(b.getMemberId(), "CHECKIN", "已开台计时",
                "您在「" + room.getRoomName() + "」已核销开台，计时开始，预计 " + s.getExpectedReleaseTime().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")) + " 释放。", null, "BOOKING", b.getId());
        return saved;
    }

    // ---------- 在用计时 ----------
    public List<UsageSession> activeSessions() {
        List<UsageSession> list = sessionMapper.selectList(new LambdaQueryWrapper<UsageSession>()
                .in(UsageSession::getStatus, 1, 2, 5).orderByDesc(UsageSession::getId));
        // 标记已超时（只读标记，不改状态，方便前端高亮）
        LocalDateTime now = LocalDateTime.now();
        for (UsageSession s : list) enrich(s);
        return list;
    }

    public UsageSession getSession(Long id) {
        UsageSession s = sessionMapper.selectById(id);
        if (s == null) throw new BizException("计时记录不存在");
        return enrich(s);
    }

    public Map<String, Object> extendInfo(Long sessionId) {
        UsageSession s = sessionMapper.selectById(sessionId);
        if (s == null) throw new BizException("计时记录不存在");
        return buildExtendInfo(s);
    }

    private Map<String, Object> buildExtendInfo(UsageSession s) {
        BookingSlot next = slotMapper.selectOne(new LambdaQueryWrapper<BookingSlot>()
                .eq(BookingSlot::getRoomId, s.getRoomId()).ne(BookingSlot::getBookingId, s.getBookingId())
                .ge(BookingSlot::getSlotStart, s.getExpectedReleaseTime())
                .orderByAsc(BookingSlot::getSlotStart).last("limit 1"));
        int maxMinutes = next == null ? 720 : Math.max(0, Dates.minutesBetween(s.getExpectedReleaseTime(), next.getSlotStart()));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("sessionId", s.getId());
        res.put("expectedReleaseTime", s.getExpectedReleaseTime());
        res.put("maxExtendMinutes", maxMinutes);
        res.put("nextConflictTime", next == null ? null : next.getSlotStart());
        return res;
    }

    // ---------- 实时计费预估（与退厢结算同一套计费口径，不含优惠券与人工减免） ----------
    public Map<String, Object> estimate(Long sessionId, LocalDateTime at, LoginUser user) {
        UsageSession s = sessionMapper.selectById(sessionId);
        if (s == null) throw new BizException("计时记录不存在");
        if (user != null && user.isCustomer() && !Objects.equals(s.getMemberId(), user.memberId())) throw new BizException("无权查看他人计时记录");
        if (s.getStatus() != null && s.getStatus() == 4) throw new BizException("该计时已结算，请查看账单明细");
        LocalDateTime end = at == null ? LocalDateTime.now() : at;
        // 按分钟计费：不足 1 分钟按 1 分钟计；预估时间不早于开始计费时间
        if (!end.isAfter(s.getBillingStartTime())) end = s.getBillingStartTime().plusMinutes(1);
        Booking b = bookingMapper.selectById(s.getBookingId());
        boolean usePkg = b != null && b.getUsePackage() != null && b.getUsePackage() == 1;
        Member member = memberMapper.selectById(s.getMemberId());
        BigDecimal rate = member == null || member.getDiscountRate() == null ? BigDecimal.ONE : member.getDiscountRate();

        BillingService.CalcResult part = billingService.calc(s.getRoomId(), s.getBillingStartTime(), end, usePkg, BigDecimal.ONE);
        BigDecimal transfer = s.getTransferAmount() == null ? BigDecimal.ZERO : s.getTransferAmount();
        BigDecimal original = transfer.add(part.getOriginalAmount()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal discount = original.multiply(BigDecimal.ONE.subtract(rate)).setScale(2, RoundingMode.HALF_UP);
        if (discount.compareTo(BigDecimal.ZERO) < 0) discount = BigDecimal.ZERO;
        BigDecimal payable = original.subtract(discount).setScale(2, RoundingMode.HALF_UP);
        BigDecimal prepaid = b == null || b.getPaidAmount() == null ? BigDecimal.ZERO : b.getPaidAmount();

        List<Map<String, Object>> segs = new ArrayList<>();
        if (transfer.compareTo(BigDecimal.ZERO) > 0) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("segmentType", 5);
            m.put("durationMinutes", s.getTransferMinutes() == null ? 0 : s.getTransferMinutes());
            m.put("unitPrice", null);
            m.put("amount", transfer.setScale(2, RoundingMode.HALF_UP));
            segs.add(m);
        }
        for (BillingService.CalcSegment cs : part.getSegments()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("segmentType", cs.getSegmentType());
            m.put("durationMinutes", cs.getDurationMinutes());
            m.put("unitPrice", cs.getUnitPrice());
            m.put("amount", cs.getAmount());
            segs.add(m);
        }

        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        Room room = roomMapper.selectById(s.getRoomId());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("sessionId", s.getId());
        res.put("roomId", s.getRoomId());
        res.put("roomName", room == null ? null : room.getRoomName());
        res.put("estimatedAt", end.format(fmt));
        res.put("checkinTime", s.getCheckinTime() == null ? null : s.getCheckinTime().format(fmt));
        res.put("billingStartTime", s.getBillingStartTime() == null ? null : s.getBillingStartTime().format(fmt));
        res.put("expectedReleaseTime", s.getExpectedReleaseTime() == null ? null : s.getExpectedReleaseTime().format(fmt));
        res.put("elapsedMinutes", Dates.minutesBetween(s.getCheckinTime(), end));
        res.put("billingMinutes", Dates.minutesBetween(s.getBillingStartTime(), end));
        res.put("overtimeMinutes", end.isAfter(s.getExpectedReleaseTime()) ? Dates.minutesBetween(s.getExpectedReleaseTime(), end) : 0);
        res.put("usePackage", usePkg ? 1 : 0);
        res.put("packageUsed", part.isPackageUsed());
        res.put("discountRate", rate);
        res.put("transferAmount", transfer.setScale(2, RoundingMode.HALF_UP));
        res.put("originalAmount", original);
        res.put("memberDiscount", discount);
        res.put("payableAmount", payable);
        res.put("prepaidAmount", prepaid.setScale(2, RoundingMode.HALF_UP));
        res.put("segments", segs);
        return res;
    }

    // ---------- 续时 ----------
    @Transactional
    public Map<String, Object> extend(Long sessionId, Integer minutes, LoginUser user) {
        UsageSession s0 = sessionMapper.selectById(sessionId);
        if (s0 == null) throw new BizException("计时记录不存在");
        return seatLockService.execute(List.of(s0.getRoomId()), 8000L, () -> extendInternal(sessionId, minutes, user));
    }

    private Map<String, Object> extendInternal(Long sessionId, Integer minutes, LoginUser user) {
        UsageSession s = sessionMapper.selectById(sessionId);
        if (s == null) throw new BizException("计时记录不存在");
        if (user.isCustomer() && !Objects.equals(s.getMemberId(), user.memberId())) throw new BizException("无权操作他人计时记录");
        if (s.getStatus() == null || (s.getStatus() != 1 && s.getStatus() != 2 && s.getStatus() != 5))
            throw new BizException("当前计时状态不可续时");
        if (minutes == null || minutes <= 0 || minutes % 30 != 0) throw new BizException("续时时长需为 30 分钟的正整数倍");
        LocalDateTime oldRelease = s.getExpectedReleaseTime();
        LocalDateTime newRelease = oldRelease.plusMinutes(minutes);
        List<BookingSlot> conflicts = slotMapper.selectList(new LambdaQueryWrapper<BookingSlot>()
                .eq(BookingSlot::getRoomId, s.getRoomId()).ne(BookingSlot::getBookingId, s.getBookingId())
                .ge(BookingSlot::getSlotStart, oldRelease).lt(BookingSlot::getSlotStart, newRelease)
                .orderByAsc(BookingSlot::getSlotStart));
        if (!conflicts.isEmpty()) {
            int max = Math.max(0, Dates.minutesBetween(oldRelease, conflicts.get(0).getSlotStart()));
            throw new BizException(409, "后续已有预订，最多还可续 " + max + " 分钟");
        }
        try {
            LocalDateTime t = oldRelease;
            while (t.isBefore(newRelease)) {
                BookingSlot slot = new BookingSlot();
                slot.setBookingId(s.getBookingId());
                slot.setRoomId(s.getRoomId());
                slot.setSlotStart(t);
                slot.setSlotMinutes(30);
                slotMapper.insert(slot);
                t = t.plusMinutes(30);
            }
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw new BizException(409, "续时时段与其他预订冲突，请刷新后重试");
        }
        s.setExpectedReleaseTime(newRelease);
        s.setUpdatedAt(LocalDateTime.now());
        sessionMapper.updateById(s);
        event(s.getId(), "EXTEND", LocalDateTime.now(), s.getRoomId(), s.getRoomId(), operatorId(user), "续时 " + minutes + " 分钟");
        notificationService.notifyMember(s.getMemberId(), "EXTEND", "续时成功",
                "您已续时 " + minutes + " 分钟，预计释放时间延至 " + newRelease.format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm")) + "。", null, "BOOKING", s.getBookingId());
        UsageSession updated = enrich(sessionMapper.selectById(sessionId));
        Map<String, Object> info = buildExtendInfo(updated);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("session", updated);
        res.put("extendInfo", info);
        return res;
    }

    // ---------- 换厢 ----------
    @Transactional
    public Map<String, Object> changeRoom(Long sessionId, Long targetRoomId, LocalDateTime switchTime, LoginUser user) {
        UsageSession s0 = sessionMapper.selectById(sessionId);
        if (s0 == null) throw new BizException("计时记录不存在");
        if (targetRoomId == null) throw new BizException("请选择目标包厢");
        List<Long> lockIds = new ArrayList<>(Arrays.asList(s0.getRoomId(), targetRoomId));
        return seatLockService.execute(lockIds, 8000L, () -> changeRoomInternal(sessionId, targetRoomId, switchTime, user));
    }

    private Map<String, Object> changeRoomInternal(Long sessionId, Long targetRoomId, LocalDateTime switchTime, LoginUser user) {
        UsageSession s = sessionMapper.selectById(sessionId);
        if (s == null) throw new BizException("计时记录不存在");
        if (user.isCustomer() && !Objects.equals(s.getMemberId(), user.memberId())) throw new BizException("无权操作他人计时记录");
        if (s.getStatus() == null || (s.getStatus() != 1 && s.getStatus() != 2 && s.getStatus() != 5))
            throw new BizException("当前计时状态不可换厢");
        if (targetRoomId == null) throw new BizException("请选择目标包厢");
        if (Objects.equals(targetRoomId, s.getRoomId())) throw new BizException("目标包厢与当前包厢相同");
        Room target = roomMapper.selectById(targetRoomId);
        if (target == null) throw new BizException("目标包厢不存在");
        if (target.getStatus() == 3) throw new BizException("目标包厢维护中，暂不可用");
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime sw = switchTime == null ? now : switchTime;
        if (sw.isBefore(s.getBillingStartTime())) sw = s.getBillingStartTime();
        if (sw.isAfter(s.getExpectedReleaseTime())) throw new BizException("切换时间已超过预计释放时间，请先续时");
        LocalDateTime floorS = Dates.floor30(sw);
        LocalDateTime release = s.getExpectedReleaseTime();
        Long occupied = slotMapper.selectCount(new LambdaQueryWrapper<BookingSlot>()
                .eq(BookingSlot::getRoomId, targetRoomId)
                .ge(BookingSlot::getSlotStart, floorS).lt(BookingSlot::getSlotStart, release));
        if (occupied > 0) throw new BizException(409, "目标包厢在该时段已有预订，请选择其他包厢或调整时间");

        Booking b = bookingMapper.selectById(s.getBookingId());
        boolean usePkg = b != null && b.getUsePackage() != null && b.getUsePackage() == 1;
        Long oldRoomId = s.getRoomId();
        BigDecimal addedAmount = BigDecimal.ZERO;
        int addedMinutes = 0;
        if (sw.isAfter(s.getBillingStartTime())) {
            BillingService.CalcResult part = billingService.calc(oldRoomId, s.getBillingStartTime(), sw, usePkg, BigDecimal.ONE);
            addedAmount = part.getOriginalAmount();
            addedMinutes = Dates.minutesBetween(s.getBillingStartTime(), sw);
        }
        // 释放原包厢尚未使用的占位
        slotMapper.delete(new LambdaQueryWrapper<BookingSlot>().eq(BookingSlot::getBookingId, s.getBookingId())
                .eq(BookingSlot::getRoomId, oldRoomId)
                .ge(BookingSlot::getSlotStart, Dates.ceil30(sw)).lt(BookingSlot::getSlotStart, release));
        try {
            LocalDateTime t = floorS;
            while (t.isBefore(release)) {
                BookingSlot slot = new BookingSlot();
                slot.setBookingId(s.getBookingId());
                slot.setRoomId(targetRoomId);
                slot.setSlotStart(t);
                slot.setSlotMinutes(30);
                slotMapper.insert(slot);
                t = t.plusMinutes(30);
            }
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw new BizException(409, "目标包厢时段刚刚被占用，请重新选择");
        }
        s.setRoomId(targetRoomId);
        s.setBillingStartTime(sw);
        s.setTransferMinutes((s.getTransferMinutes() == null ? 0 : s.getTransferMinutes()) + addedMinutes);
        s.setTransferAmount((s.getTransferAmount() == null ? BigDecimal.ZERO : s.getTransferAmount()).add(addedAmount).setScale(2, RoundingMode.HALF_UP));
        s.setUpdatedAt(LocalDateTime.now());
        sessionMapper.updateById(s);
        // 更新原包厢状态
        Long oldActive = sessionMapper.selectCount(new LambdaQueryWrapper<UsageSession>()
                .eq(UsageSession::getRoomId, oldRoomId).in(UsageSession::getStatus, 1, 2, 5).ne(UsageSession::getId, s.getId()));
        if (oldActive == 0) {
            Room old = roomMapper.selectById(oldRoomId);
            if (old != null && old.getStatus() != 3) { old.setStatus(0); roomMapper.updateById(old); }
        }
        target.setStatus(2);
        roomMapper.updateById(target);
        event(s.getId(), "CHANGE_ROOM", sw, oldRoomId, targetRoomId, operatorId(user),
                "换厢结转 " + addedMinutes + " 分钟 / " + addedAmount + " 元");
        Room oldRoomObj = roomMapper.selectById(oldRoomId);
        String oldName = oldRoomObj == null ? "原包厢" : oldRoomObj.getRoomName();
        notificationService.notifyMember(s.getMemberId(), "CHANGE_ROOM", "换厢成功",
                "已从「" + oldName + "」换至「" + target.getRoomName() + "」，此前已用 " + addedMinutes + " 分钟 / ￥" + addedAmount + " 已结转到新包厢账单，继续计时。", null, "BOOKING", s.getBookingId());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("session", enrich(sessionMapper.selectById(sessionId)));
        res.put("transferAddedAmount", addedAmount);
        res.put("transferAddedMinutes", addedMinutes);
        return res;
    }

    // ---------- 临时离场 / 返回 ----------
    @Transactional
    public UsageSession leave(Long sessionId, LoginUser user) {
        UsageSession s = sessionMapper.selectById(sessionId);
        if (s == null) throw new BizException("计时记录不存在");
        if (user.isCustomer() && !Objects.equals(s.getMemberId(), user.memberId())) throw new BizException("无权操作他人计时记录");
        if (s.getStatus() == null || s.getStatus() != 1) throw new BizException("当前状态不可办理临时离场");
        s.setStatus(2);
        s.setUpdatedAt(LocalDateTime.now());
        sessionMapper.updateById(s);
        event(s.getId(), "LEAVE", LocalDateTime.now(), s.getRoomId(), s.getRoomId(), operatorId(user), "临时离场，计时继续");
        return enrich(sessionMapper.selectById(sessionId));
    }

    @Transactional
    public UsageSession returnBack(Long sessionId, LoginUser user) {
        UsageSession s = sessionMapper.selectById(sessionId);
        if (s == null) throw new BizException("计时记录不存在");
        if (user.isCustomer() && !Objects.equals(s.getMemberId(), user.memberId())) throw new BizException("无权操作他人计时记录");
        if (s.getStatus() == null || s.getStatus() != 2) throw new BizException("当前状态不在临时离场中");
        s.setStatus(1);
        s.setUpdatedAt(LocalDateTime.now());
        sessionMapper.updateById(s);
        event(s.getId(), "RETURN", LocalDateTime.now(), s.getRoomId(), s.getRoomId(), operatorId(user), "临时离场返回，继续计时");
        return enrich(sessionMapper.selectById(sessionId));
    }

    // ---------- 退厢结算 ----------
    @Transactional
    public Bill checkout(Long sessionId, LocalDateTime endTime, String payMethod, Long couponId,
                         BigDecimal manualDiscount, String adjustReason, LoginUser user) {
        UsageSession s = sessionMapper.selectById(sessionId);
        if (s == null) throw new BizException("计时记录不存在");
        if (user.isCustomer() && !Objects.equals(s.getMemberId(), user.memberId())) throw new BizException("无权操作他人计时记录");
        if (s.getStatus() != null && s.getStatus() == 4) throw new BizException("该订单已结算");
        LocalDateTime end = endTime == null ? LocalDateTime.now() : endTime;
        if (!end.isAfter(s.getCheckinTime())) throw new BizException("退厢时间必须晚于核销时间");
        if (end.isBefore(s.getBillingStartTime())) throw new BizException("退厢时间不能早于当前包厢开始计费时间");

        Booking b = bookingMapper.selectById(s.getBookingId());
        boolean usePkg = b != null && b.getUsePackage() != null && b.getUsePackage() == 1;
        Member member = memberMapper.selectById(s.getMemberId());
        BigDecimal rate = member == null || member.getDiscountRate() == null ? BigDecimal.ONE : member.getDiscountRate();

        BillingService.CalcResult part = billingService.calc(s.getRoomId(), s.getBillingStartTime(), end, usePkg, BigDecimal.ONE);
        BigDecimal transferAmount = s.getTransferAmount() == null ? BigDecimal.ZERO : s.getTransferAmount();
        BigDecimal original = transferAmount.add(part.getOriginalAmount()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal discount = original.multiply(BigDecimal.ONE.subtract(rate)).setScale(2, RoundingMode.HALF_UP);
        if (discount.compareTo(BigDecimal.ZERO) < 0) discount = BigDecimal.ZERO;
        BigDecimal afterMember = original.subtract(discount);
        // 优惠券（按会员选择，门槛按原价判断）
        CouponService.CouponCalc couponCalc = couponService.calc(couponId, s.getMemberId(), original, afterMember);
        BigDecimal couponDiscount = couponCalc.getDiscount();
        BigDecimal afterCoupon = afterMember.subtract(couponDiscount).max(BigDecimal.ZERO);
        // 店长人工减免
        BigDecimal manual = manualDiscount == null ? BigDecimal.ZERO : manualDiscount.setScale(2, RoundingMode.HALF_UP);
        if (manual.compareTo(BigDecimal.ZERO) < 0) throw new BizException("减免金额不能为负数");
        if (manual.compareTo(BigDecimal.ZERO) > 0) {
            if (!user.isManager()) throw new BizException(403, "仅店长可进行人工减免");
            if (adjustReason == null || adjustReason.isBlank()) throw new BizException("人工减免需填写减免原因");
            if (manual.compareTo(afterCoupon) > 0) throw new BizException("减免金额不能超过折后应付金额");
        }
        BigDecimal payable = afterCoupon.subtract(manual).setScale(2, RoundingMode.HALF_UP);
        if (payable.compareTo(BigDecimal.ZERO) < 0) payable = new BigDecimal("0.00");

        Long operatorId = user.isCustomer() ? null : user.id();
        Bill bill = new Bill();
        bill.setBillNo("BILL" + System.currentTimeMillis() + ThreadLocalRandom.current().nextInt(100, 999));
        bill.setSessionId(s.getId());
        bill.setBookingId(s.getBookingId());
        bill.setMemberId(s.getMemberId());
        bill.setOriginalAmount(original);
        bill.setMemberDiscount(discount);
        bill.setCouponDiscount(couponDiscount);
        bill.setManualDiscount(manual);
        bill.setAdjustReason(manual.compareTo(BigDecimal.ZERO) > 0 ? adjustReason : null);
        bill.setAdjustBy(manual.compareTo(BigDecimal.ZERO) > 0 ? user.id() : null);
        bill.setPayableAmount(payable);
        bill.setPaidAmount(BigDecimal.ZERO);
        bill.setPayStatus(0);
        bill.setSettledAt(end);
        bill.setCreatedAt(LocalDateTime.now());
        billMapper.insert(bill);
        couponService.markUsed(couponCalc.getCoupon(), bill.getId());

        int sort = 0;
        if (transferAmount.compareTo(BigDecimal.ZERO) > 0) {
            BillingSegment seg = new BillingSegment();
            seg.setBillId(bill.getId());
            seg.setSessionId(s.getId());
            seg.setSegmentType(5);
            seg.setSegmentStart(s.getCheckinTime());
            seg.setSegmentEnd(s.getBillingStartTime());
            seg.setDurationMinutes(s.getTransferMinutes() == null ? 0 : s.getTransferMinutes());
            seg.setAmount(transferAmount);
            seg.setSortNo(++sort);
            segmentMapper.insert(seg);
        }
        for (BillingService.CalcSegment cs : part.getSegments()) {
            BillingSegment seg = new BillingSegment();
            seg.setBillId(bill.getId());
            seg.setSessionId(s.getId());
            seg.setSegmentType(cs.getSegmentType());
            seg.setSegmentStart(cs.getSegmentStart());
            seg.setSegmentEnd(cs.getSegmentEnd());
            seg.setPeriodType(cs.getPeriodType());
            seg.setUnitPrice(cs.getUnitPrice());
            seg.setDurationMinutes(cs.getDurationMinutes());
            seg.setAmount(cs.getAmount());
            seg.setSortNo(++sort);
            segmentMapper.insert(seg);
        }

        String method = payMethod == null ? "ONLINE" : payMethod.toUpperCase();
        // 订厢时已支付的金额作为预付款抵扣本次账单，多退少补
        BigDecimal prepaid = b == null || b.getPaidAmount() == null ? BigDecimal.ZERO : b.getPaidAmount();
        BigDecimal due = payable.subtract(prepaid).setScale(2, RoundingMode.HALF_UP);
        if (due.compareTo(BigDecimal.ZERO) > 0) {
            if ("WALLET".equals(method)) {
                walletService.deduct(s.getMemberId(), due, bill.getId(), s.getBookingId(), operatorId, "包厢消费补差");
                bill.setPayMethod(2);
            } else {
                bill.setPayMethod(1); // 演示环境：在线支付模拟成功
            }
        } else if (due.compareTo(BigDecimal.ZERO) < 0) {
            BigDecimal over = due.negate();
            if (b != null && b.getPayMethod() != null && b.getPayMethod() == 2) {
                walletService.refund(s.getMemberId(), over, s.getBookingId(), "结算退差");
            }
            bill.setPayMethod(b != null && b.getPayMethod() != null ? b.getPayMethod() : 1);
        } else {
            bill.setPayMethod(b != null && b.getPayMethod() != null ? b.getPayMethod() : 1);
        }
        bill.setPaidAmount(payable);
        bill.setPayStatus(1);
        bill.setSettledAt(end);
        billMapper.updateById(bill);

        s.setStatus(4);
        s.setCheckoutTime(end);
        s.setUpdatedAt(LocalDateTime.now());
        sessionMapper.updateById(s);
        if (b != null) {
            b.setStatus(3);
            b.setUpdatedAt(LocalDateTime.now());
            bookingMapper.updateById(b);
        }
        slotMapper.delete(new LambdaQueryWrapper<BookingSlot>()
                .eq(BookingSlot::getBookingId, s.getBookingId()).ge(BookingSlot::getSlotStart, end));
        Long stillActive = sessionMapper.selectCount(new LambdaQueryWrapper<UsageSession>()
                .eq(UsageSession::getRoomId, s.getRoomId()).in(UsageSession::getStatus, 1, 2, 5).ne(UsageSession::getId, s.getId()));
        Room room = roomMapper.selectById(s.getRoomId());
        if (room != null && stillActive == 0 && room.getStatus() != 3) {
            room.setStatus(0);
            roomMapper.updateById(room);
        }
        event(s.getId(), "CHECKOUT", end, s.getRoomId(), s.getRoomId(), operatorId, "退厢结算，应付 " + payable + " 元（预付 " + prepaid + " 元）");
        Room checkoutRoom = roomMapper.selectById(s.getRoomId());
        String roomNameForMsg = checkoutRoom == null ? "包厢" : checkoutRoom.getRoomName();
        notificationService.notifyMember(s.getMemberId(), "CHECKOUT", "结算完成",
                "您在「" + roomNameForMsg + "」的消费已结算，应付 ￥" + payable + "，账单号 " + bill.getBillNo() + "。", null, "BOOKING", s.getBookingId());
        logService.log(user, manual.compareTo(BigDecimal.ZERO) > 0 ? "MANUAL_DISCOUNT" : "CHECKOUT", "BILL", bill.getId(),
                "包厢「" + roomNameForMsg + "」结算：原价 " + original + "，会员折扣 " + discount + "，优惠券 " + couponDiscount
                        + "，人工减免 " + manual + (manual.compareTo(BigDecimal.ZERO) > 0 ? "（原因：" + adjustReason + "）" : "") + "，应付 " + payable + "，账单号 " + bill.getBillNo());
        return billDetail(bill.getId(), user);
    }

    // ---------- 账单 ----------
    public List<Bill> listBills(LoginUser user) {
        LambdaQueryWrapper<Bill> w = new LambdaQueryWrapper<>();
        if (user.isCustomer()) w.eq(Bill::getMemberId, user.memberId());
        w.orderByDesc(Bill::getId);
        List<Bill> bills = billMapper.selectList(w);
        for (Bill b : bills) enrichBill(b, false);
        return bills;
    }

    public Bill billDetail(Long billId, LoginUser user) {
        Bill bill = billMapper.selectById(billId);
        if (bill == null) throw new BizException("账单不存在");
        if (user.isCustomer() && !Objects.equals(bill.getMemberId(), user.memberId())) throw new BizException("无权查看他人账单");
        enrichBill(bill, true);
        bill.setSegments(segmentMapper.selectList(new LambdaQueryWrapper<BillingSegment>()
                .eq(BillingSegment::getBillId, billId).orderByAsc(BillingSegment::getSortNo)));
        return bill;
    }

    private void enrichBill(Bill bill, boolean withSession) {
        Member m = memberMapper.selectById(bill.getMemberId());
        bill.setMemberName(m == null ? null : m.getNickname());
        UsageSession s = sessionMapper.selectById(bill.getSessionId());
        if (s != null) {
            Room r = roomMapper.selectById(s.getRoomId());
            bill.setRoomName(r == null ? null : r.getRoomName());
            Booking b = bookingMapper.selectById(s.getBookingId());
            bill.setBookingNo(b == null ? null : b.getBookingNo());
            if (withSession) {
                bill.setCheckinTime(s.getCheckinTime());
                bill.setCheckoutTime(s.getCheckoutTime());
                bill.setTotalMinutes(Dates.minutesBetween(s.getCheckinTime(), s.getCheckoutTime()));
            }
        }
    }

    public List<SessionEvent> events(Long sessionId) {
        return eventMapper.selectList(new LambdaQueryWrapper<SessionEvent>()
                .eq(SessionEvent::getSessionId, sessionId).orderByAsc(SessionEvent::getId));
    }

    private UsageSession enrich(UsageSession s) {
        if (s == null) return null;
        Room r = roomMapper.selectById(s.getRoomId());
        Member m = memberMapper.selectById(s.getMemberId());
        Booking b = bookingMapper.selectById(s.getBookingId());
        s.setRoomName(r == null ? null : r.getRoomName());
        s.setMemberName(m == null ? null : m.getNickname());
        s.setBookingNo(b == null ? null : b.getBookingNo());
        s.setUsePackage(b == null ? 0 : b.getUsePackage());
        return s;
    }

    private void event(Long sessionId, String type, LocalDateTime time, Long fromRoom, Long toRoom, Long operatorId, String remark) {
        SessionEvent e = new SessionEvent();
        e.setSessionId(sessionId);
        e.setEventType(type);
        e.setEventTime(time);
        e.setFromRoomId(fromRoom);
        e.setToRoomId(toRoom);
        e.setOperatorId(operatorId);
        e.setRemark(remark);
        eventMapper.insert(e);
    }

    private static Long operatorId(LoginUser u) { return u == null || u.isCustomer() ? null : u.id(); }
}
