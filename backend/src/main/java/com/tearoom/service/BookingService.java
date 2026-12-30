package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.AuthContext;
import com.tearoom.common.BizException;
import com.tearoom.common.BusinessHours;
import com.tearoom.common.Dates;
import com.tearoom.common.LoginUser;
import com.tearoom.entity.*;
import com.tearoom.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class BookingService {
    private final BookingMapper bookingMapper;
    private final BookingSlotMapper slotMapper;
    private final MemberMapper memberMapper;
    private final RoomMapper roomMapper;
    private final WalletService walletService;
    private final BillingService billingService;
    private final SeatLockService seatLockService;
    private final NotificationService notificationService;
    private final OperationLogService logService;
    private final SysConfigService sysConfigService;
    private final ObjectProvider<PaymentService> paymentServiceProvider;
    private final StoreStatusService storeStatusService;

    public Map<String, Object> quote(Long roomId, LocalDateTime start, LocalDateTime end, boolean usePackage, Long memberId) {
        BusinessHours.requireBookingWindow(start, end);
        Member m = memberId == null ? null : memberMapper.selectById(memberId);
        BigDecimal rate = m == null || m.getDiscountRate() == null ? BigDecimal.ONE : m.getDiscountRate();
        BillingService.CalcResult r = billingService.calc(roomId, start, end, usePackage, rate);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("originalAmount", r.getOriginalAmount());
        res.put("memberDiscount", r.getMemberDiscount());
        res.put("payableAmount", r.getPayableAmount());
        res.put("totalMinutes", r.getTotalMinutes());
        res.put("packageUsed", r.isPackageUsed());
        res.put("discountRate", rate);
        res.put("segments", r.getSegments());
        return res;
    }

    public List<Room> availableRooms(LocalDateTime start, LocalDateTime end) {
        BusinessHours.requireBookingWindow(start, end);
        storeStatusService.requireOpen();
        Set<Long> occupied = slotMapper.selectList(new LambdaQueryWrapper<BookingSlot>()
                        .ge(BookingSlot::getSlotStart, start).lt(BookingSlot::getSlotStart, end))
                .stream().map(BookingSlot::getRoomId).collect(Collectors.toSet());
        return roomMapper.selectList(new LambdaQueryWrapper<Room>().ne(Room::getStatus, 3).orderByAsc(Room::getSortNo))
                .stream().filter(r -> !occupied.contains(r.getId())).collect(Collectors.toList());
    }

    @Transactional
    public Booking create(LoginUser user, Map<String, Object> body) {
        Long lockRoomId = toLong(body.get("roomId"));
        if (lockRoomId == null) throw new BizException("请选择包厢");
        storeStatusService.requireOpen();
        return seatLockService.execute(List.of(lockRoomId), 8000L, () -> createInternal(user, body));
    }

    private Booking createInternal(LoginUser user, Map<String, Object> body) {
        Long memberId;
        if (user.isCustomer()) memberId = user.memberId();
        else memberId = toLong(body.get("memberId"));
        if (memberId == null) throw new BizException("请选择订厢会员");
        Long roomId = toLong(body.get("roomId"));
        if (roomId == null) throw new BizException("请选择包厢");
        LocalDateTime start = Dates.parse((String) body.get("startTime"));
        LocalDateTime end = Dates.parse((String) body.get("endTime"));
        if (start == null || end == null || !end.isAfter(start)) throw new BizException("请选择正确的起止时间");
        if (start.getSecond() != 0 || start.getNano() != 0 || end.getSecond() != 0 || end.getNano() != 0
                || start.getMinute() % 30 != 0 || end.getMinute() % 30 != 0)
            throw new BizException("订厢时间需为 30 分钟的整数倍");
        BusinessHours.requireBookingWindow(start, end);
        boolean usePackage = Boolean.TRUE.equals(body.get("usePackage")) || "true".equals(String.valueOf(body.get("usePackage")));
        Room room = roomMapper.selectById(roomId);
        if (room == null) throw new BizException("包厢不存在");
        if (room.getStatus() == 3) throw new BizException("该包厢维护中，暂不可预订");
        Member member = memberMapper.selectById(memberId);
        if (member == null) throw new BizException("会员不存在");
        if (member.getBlacklistUntil() != null && member.getBlacklistUntil().isAfter(LocalDateTime.now())) {
            throw new BizException(403, "因多次爽约，该会员暂被限制预订至 "
                    + member.getBlacklistUntil().format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                    + "，请联系门店解除限制");
        }

        // 预检冲突并给出可替代包厢
        Long conflict = slotMapper.selectCount(new LambdaQueryWrapper<BookingSlot>()
                .eq(BookingSlot::getRoomId, roomId).ge(BookingSlot::getSlotStart, start).lt(BookingSlot::getSlotStart, end));
        if (conflict > 0) throw conflictError(start, end, roomId);

        BigDecimal rate = member.getDiscountRate() == null ? BigDecimal.ONE : member.getDiscountRate();
        BillingService.CalcResult calc = billingService.calc(roomId, start, end, usePackage, rate);

        Booking b = new Booking();
        b.setBookingNo("B" + System.currentTimeMillis() + ThreadLocalRandom.current().nextInt(100, 999));
        b.setMemberId(memberId);
        b.setRoomId(roomId);
        b.setStartTime(start);
        b.setEndTime(end);
        b.setUsePackage(usePackage ? 1 : 0);
        b.setStatus(0);
        b.setTotalAmount(calc.getPayableAmount());
        b.setPaidAmount(BigDecimal.ZERO);
        b.setDepositAmount(BigDecimal.ZERO);
        b.setEntryCode(String.valueOf(ThreadLocalRandom.current().nextInt(100000, 1000000)));
        b.setRefundAmount(BigDecimal.ZERO);
        b.setCreatedAt(LocalDateTime.now());
        b.setUpdatedAt(LocalDateTime.now());
        bookingMapper.insert(b);

        try {
            LocalDateTime t = start;
            while (t.isBefore(end)) {
                BookingSlot s = new BookingSlot();
                s.setBookingId(b.getId());
                s.setRoomId(roomId);
                s.setSlotStart(t);
                s.setSlotMinutes(30);
                slotMapper.insert(s);
                t = t.plusMinutes(30);
            }
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw new BizException(409, "该包厢在所选时段刚刚被预订，请刷新后重新选择");
        }
        Booking saved = enrichOne(bookingMapper.selectById(b.getId()));
        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm");
        notificationService.notifyMember(memberId, "BOOKING", "订厢成功，待支付",
                "您已预订「" + room.getRoomName() + "」，时段 " + start.format(fmt) + " ~ " + end.format(fmt)
                        + "，应付 ￥" + b.getTotalAmount() + "，入场码 " + b.getEntryCode() + "，请尽快完成支付。", null, "BOOKING", b.getId());
        return saved;
    }

    private BizException conflictError(LocalDateTime start, LocalDateTime end, Long excludeRoomId) {
        List<String> names = availableRooms(start, end).stream().map(Room::getRoomName)
                .filter(n -> n != null).collect(Collectors.toList());
        String msg = "该包厢在所选时段已被预订";
        if (!names.isEmpty()) msg += "，可改选：" + String.join("、", names);
        return new BizException(409, msg);
    }

    @Transactional
    public Booking pay(Long bookingId, String payMethod, LoginUser user) {
        Booking b = bookingMapper.selectById(bookingId);
        if (b == null) throw new BizException("订厢单不存在");
        if (user.isCustomer() && !Objects.equals(b.getMemberId(), user.memberId())) throw new BizException("无权操作他人订单");
        if (b.getStatus() != 0) throw new BizException("当前订单状态不允许支付");
        Long operatorId = user.isCustomer() ? null : user.id();
        String method = payMethod == null ? "ONLINE" : payMethod.toUpperCase();
        BigDecimal total = b.getTotalAmount() == null ? BigDecimal.ZERO : b.getTotalAmount();
        BigDecimal paid = b.getPaidAmount() == null ? BigDecimal.ZERO : b.getPaidAmount();
        BigDecimal due = total.subtract(paid).setScale(2, RoundingMode.HALF_UP);
        if (due.compareTo(BigDecimal.ZERO) <= 0) {
            due = BigDecimal.ZERO;
        } else if ("WALLET".equals(method)) {
            walletService.deduct(b.getMemberId(), due, null, b.getId(), operatorId, "订厢支付");
            b.setPayMethod(2);
        } else {
            b.setPayMethod(1); // 在线支付（演示环境模拟支付成功）
        }
        b.setPaidAmount(paid.add(due));
        b.setStatus(1);
        b.setUpdatedAt(LocalDateTime.now());
        bookingMapper.updateById(b);
        Booking enriched = enrichOne(b);
        notificationService.notifyMember(b.getMemberId(), "PAID", "订厢支付成功",
                "您预订的「" + enriched.getRoomName() + "」已支付 ￥" + b.getPaidAmount() + "，入场码 " + b.getEntryCode() + "，请准时到店核销。", null, "BOOKING", b.getId());
        return enriched;
    }

    @Transactional
    public Map<String, Object> cancel(Long bookingId, String reason, LoginUser user) {
        Booking b = bookingMapper.selectById(bookingId);
        if (b == null) throw new BizException("订厢单不存在");
        if (user.isCustomer() && !Objects.equals(b.getMemberId(), user.memberId())) throw new BizException("无权操作他人订单");
        if (b.getStatus() != 0 && b.getStatus() != 1) throw new BizException("当前订单状态不允许取消");
        long mins = Duration.between(LocalDateTime.now(), b.getStartTime()).toMinutes();
        int freeHours = sysConfigService.intVal("cancel_free_hours", 4);
        int halfHours = sysConfigService.intVal("cancel_half_hours", 2);
        int halfRatioPct = sysConfigService.intVal("cancel_half_ratio", 50);
        double ratio = mins >= freeHours * 60L ? 1.0 : (mins >= halfHours * 60L ? halfRatioPct / 100.0 : 0.0);
        BigDecimal refund = BigDecimal.ZERO;
        BigDecimal paid = b.getPaidAmount() == null ? BigDecimal.ZERO : b.getPaidAmount();
        if (paid.compareTo(BigDecimal.ZERO) > 0) {
            refund = paid.multiply(new BigDecimal(ratio)).setScale(2, RoundingMode.HALF_UP);
            if (refund.compareTo(BigDecimal.ZERO) > 0 && b.getPayMethod() != null && b.getPayMethod() == 2) {
                walletService.refund(b.getMemberId(), refund, b.getId(), "取消订厢退款");
            } else if (refund.compareTo(BigDecimal.ZERO) > 0 && b.getPayMethod() != null && b.getPayMethod() == 1) {
                // 微信支付框架退款：对该订厢单已成功的支付单按规则退款（模拟模式同步成功）
                paymentServiceProvider.getObject().refundForBiz("BOOKING", b.getId(), refund, "取消订厢退款");
            }
        }
        slotMapper.delete(new LambdaQueryWrapper<BookingSlot>().eq(BookingSlot::getBookingId, b.getId()));
        b.setStatus(4);
        b.setRefundAmount(refund);
        b.setCancelReason(reason == null ? "用户取消" : reason);
        b.setUpdatedAt(LocalDateTime.now());
        bookingMapper.updateById(b);
        paymentServiceProvider.getObject().closePendingForBiz("BOOKING", b.getId());
        Booking enriched = enrichOne(b);
        notificationService.notifyMember(b.getMemberId(), "CANCEL", "订厢已取消",
                "您预订的「" + enriched.getRoomName() + "」已取消" + (refund.compareTo(BigDecimal.ZERO) > 0 ? "，退款 ￥" + refund + " 已按规则处理" : "") + "。", null, "BOOKING", b.getId());
        logService.log(user, "CANCEL_BOOKING", "BOOKING", b.getId(), "取消订厢「" + enriched.getRoomName() + "」，已付 " + paid + "，退款 " + refund + "，原因：" + b.getCancelReason());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("refundAmount", refund);
        res.put("refundRatio", ratio);
        res.put("booking", enriched);
        return res;
    }

    // ---------- 改约 ----------
    @Transactional
    public Map<String, Object> reschedule(Long bookingId, Map<String, Object> body, LoginUser user) {
        Booking b0 = bookingMapper.selectById(bookingId);
        if (b0 == null) throw new BizException("订厢单不存在");
        if (user.isCustomer() && !Objects.equals(b0.getMemberId(), user.memberId())) throw new BizException("无权操作他人订单");
        if (b0.getStatus() != 0 && b0.getStatus() != 1) throw new BizException("仅未核销的订厢单可以改约");
        storeStatusService.requireOpen();
        Long newRoomId = toLong(body.get("roomId"));
        if (newRoomId == null) newRoomId = b0.getRoomId();
        LocalDateTime start = Dates.parse(body.get("startTime") == null ? null : String.valueOf(body.get("startTime")));
        LocalDateTime end = Dates.parse(body.get("endTime") == null ? null : String.valueOf(body.get("endTime")));
        if (start == null || end == null || !end.isAfter(start)) throw new BizException("请选择正确的改约起止时间");
        if (start.getSecond() != 0 || start.getNano() != 0 || end.getSecond() != 0 || end.getNano() != 0
                || start.getMinute() % 30 != 0 || end.getMinute() % 30 != 0)
            throw new BizException("改约时间需为 30 分钟的整数倍");
        BusinessHours.requireBookingWindow(start, end);
        if (!start.isAfter(LocalDateTime.now())) throw new BizException("改约时间必须晚于当前时间");
        final Long lockRoomId = newRoomId;
        List<Long> lockIds = new ArrayList<>(Arrays.asList(b0.getRoomId(), lockRoomId));
        return seatLockService.execute(lockIds, 8000L, () -> rescheduleInternal(bookingId, lockRoomId, start, end, user));
    }

    private Map<String, Object> rescheduleInternal(Long bookingId, Long newRoomId, LocalDateTime start, LocalDateTime end, LoginUser user) {
        Booking b = bookingMapper.selectById(bookingId);
        if (b.getStatus() != 0 && b.getStatus() != 1) throw new BizException("仅未核销的订厢单可以改约");
        Room room = roomMapper.selectById(newRoomId);
        if (room == null) throw new BizException("目标包厢不存在");
        if (room.getStatus() == 3) throw new BizException("目标包厢维护中，暂不可改约");
        Member member = memberMapper.selectById(b.getMemberId());
        BigDecimal rate = member == null || member.getDiscountRate() == null ? BigDecimal.ONE : member.getDiscountRate();
        boolean usePkg = b.getUsePackage() != null && b.getUsePackage() == 1;
        BillingService.CalcResult calc = billingService.calc(newRoomId, start, end, usePkg, rate);
        BigDecimal newTotal = calc.getPayableAmount();
        BigDecimal paid = b.getPaidAmount() == null ? BigDecimal.ZERO : b.getPaidAmount();
        BigDecimal oldTotal = b.getTotalAmount() == null ? BigDecimal.ZERO : b.getTotalAmount();

        // 先释放旧占位，再占用新时段（同一事务内，如新时段冲突会整体回滚恢复旧占位）
        slotMapper.delete(new LambdaQueryWrapper<BookingSlot>().eq(BookingSlot::getBookingId, b.getId()));
        try {
            LocalDateTime t = start;
            while (t.isBefore(end)) {
                BookingSlot s = new BookingSlot();
                s.setBookingId(b.getId());
                s.setRoomId(newRoomId);
                s.setSlotStart(t);
                s.setSlotMinutes(30);
                slotMapper.insert(s);
                t = t.plusMinutes(30);
            }
        } catch (org.springframework.dao.DuplicateKeyException e) {
            throw new BizException(409, "新时段已被预订，请重新选择");
        }

        String diffMsg;
        if (b.getStatus() == 1) {
            BigDecimal diff = newTotal.subtract(paid).setScale(2, RoundingMode.HALF_UP);
            if (diff.compareTo(BigDecimal.ZERO) > 0) {
                b.setStatus(0); // 需补差支付
                diffMsg = "改约后金额增加，需补差 ￥" + diff;
            } else if (diff.compareTo(BigDecimal.ZERO) < 0) {
                BigDecimal refund = diff.negate();
                if (b.getPayMethod() != null && b.getPayMethod() == 2) {
                    walletService.refund(b.getMemberId(), refund, b.getId(), "改约退差");
                } else if (b.getPayMethod() != null && b.getPayMethod() == 1) {
                    paymentServiceProvider.getObject().refundForBiz("BOOKING", b.getId(), refund, "改约退差");
                }
                b.setRefundAmount((b.getRefundAmount() == null ? BigDecimal.ZERO : b.getRefundAmount()).add(refund));
                b.setPaidAmount(newTotal);
                diffMsg = "改约后金额减少，已退差 ￥" + refund;
            } else {
                diffMsg = "改约后金额不变";
            }
        } else {
            diffMsg = "原订单未支付，请按新金额支付";
        }
        b.setRoomId(newRoomId);
        b.setStartTime(start);
        b.setEndTime(end);
        b.setTotalAmount(newTotal);
        b.setUpdatedAt(LocalDateTime.now());
        bookingMapper.updateById(b);
        paymentServiceProvider.getObject().closePendingForBiz("BOOKING", b.getId());
        Booking enriched = enrichOne(b);
        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm");
        logService.log(user, "RESCHEDULE", "BOOKING", b.getId(),
                "改约至「" + room.getRoomName() + "」" + start.format(fmt) + " ~ " + end.format(fmt) + "，原金额 " + oldTotal + "，新金额 " + newTotal + "；" + diffMsg);
        notificationService.notifyMember(b.getMemberId(), "RESCHEDULE", "改约成功",
                "您已改约至「" + room.getRoomName() + "」" + start.format(fmt) + " ~ " + end.format(fmt) + "，应付 ￥" + newTotal + "（" + diffMsg + "）。", null, "BOOKING", b.getId());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("booking", enriched);
        res.put("newTotal", newTotal);
        res.put("message", diffMsg);
        return res;
    }

    public List<Booking> list(LoginUser user, Integer status) {
        LambdaQueryWrapper<Booking> w = new LambdaQueryWrapper<>();
        if (user.isCustomer()) w.eq(Booking::getMemberId, user.memberId());
        if (status != null) w.eq(Booking::getStatus, status);
        w.orderByDesc(Booking::getId);
        List<Booking> list = bookingMapper.selectList(w);
        Map<Long, Member> members = memberMapper.selectList(null).stream().collect(Collectors.toMap(Member::getId, m -> m));
        Map<Long, Room> rooms = roomMapper.selectList(null).stream().collect(Collectors.toMap(Room::getId, r -> r));
        for (Booking b : list) {
            Member m = members.get(b.getMemberId());
            Room r = rooms.get(b.getRoomId());
            b.setMemberName(m == null ? null : m.getNickname());
            b.setRoomName(r == null ? null : r.getRoomName());
        }
        return list;
    }

    public Booking enrichOne(Booking b) {
        if (b == null) return null;
        Member m = memberMapper.selectById(b.getMemberId());
        Room r = roomMapper.selectById(b.getRoomId());
        b.setMemberName(m == null ? null : m.getNickname());
        b.setRoomName(r == null ? null : r.getRoomName());
        return b;
    }

    private static Long toLong(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        if (o instanceof Number n) return n.longValue();
        return Long.parseLong(String.valueOf(o));
    }
}
