package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.entity.*;
import com.tearoom.mapper.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 定时任务：待支付超时自动取消、开场提醒、释放提醒、超时检测、存茶临期提醒、迟到爽约处理与信用限制。
 * 各项时间阈值与次数限制取自 t_sys_config（店长可在后台“运营规则”中调整）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotifyScheduler {
    private final BookingMapper bookingMapper;
    private final BookingSlotMapper slotMapper;
    private final UsageSessionMapper sessionMapper;
    private final SessionEventMapper eventMapper;
    private final RoomMapper roomMapper;
    private final MemberMapper memberMapper;
    private final TeaStorageMapper teaStorageMapper;
    private final NotificationService notificationService;
    private final SysConfigService sysConfigService;
    private final OperationLogService logService;
    private final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");
    private final DateTimeFormatter MDHM = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    @Scheduled(fixedDelay = 60_000, initialDelay = 20_000)
    public void scheduledRun() {
        try {
            Map<String, Object> r = runAll();
            int total = 0;
            for (Object v : r.values()) if (v instanceof Integer) total += (Integer) v;
            if (total > 0) log.info("通知定时任务完成：{}", r);
        } catch (Exception e) {
            log.warn("通知定时任务执行失败：{}", e.getMessage());
        }
    }

    public Map<String, Object> runAll() {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("payTimeout", payTimeoutCheck());
        res.put("startRemind", startRemind());
        res.put("releaseRemind", releaseRemind());
        res.put("overtime", overtimeCheck());
        res.put("teaExpire", teaExpireRemind());
        res.put("noShow", noShowCheck());
        return res;
    }

    /** 待支付超时：创建后超过配置分钟数仍未支付，自动取消并释放时段（对应论文中的“超时自动释放”） */
    public int payTimeoutCheck() {
        LocalDateTime now = LocalDateTime.now();
        int timeoutMin = sysConfigService.intVal("unpaid_timeout_minutes", 15);
        LocalDateTime cutoff = now.minusMinutes(timeoutMin);
        List<Booking> list = bookingMapper.selectList(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getStatus, 0).lt(Booking::getCreatedAt, cutoff));
        int added = 0;
        for (Booking b : list) {
            b.setStatus(4);
            b.setCancelReason("超时未支付，系统自动取消");
            b.setUpdatedAt(now);
            bookingMapper.updateById(b);
            slotMapper.delete(new LambdaQueryWrapper<BookingSlot>().eq(BookingSlot::getBookingId, b.getId()));
            Room room = roomMapper.selectById(b.getRoomId());
            String roomName = room == null ? "包厢" : room.getRoomName();
            boolean ok = notificationService.notifyOnce("MEMBER", b.getMemberId(), "PAY_TIMEOUT", "订厢超时未支付，已自动取消",
                    "您预订的「" + roomName + "」超过 " + timeoutMin + " 分钟未支付，订单已自动取消并释放时段，如需使用请重新预订。",
                    "paytimeout_" + b.getId(), "BOOKING", b.getId());
            if (ok) added++;
            logService.log(null, "AUTO_CANCEL_UNPAID", "BOOKING", b.getId(),
                    "待支付超过 " + timeoutMin + " 分钟，系统自动取消订厢「" + roomName + "」并释放时段");
        }
        return added;
    }

    /** 迟到爽约处理：已支付未核销且超过开场保留时间的订厢自动标记爽约、释放时段并累计爽约次数 */
    public int noShowCheck() {
        LocalDateTime now = LocalDateTime.now();
        int grace = sysConfigService.intVal("noshow_grace_minutes", 30);
        int limit = sysConfigService.intVal("noshow_limit", 3);
        int blockDays = sysConfigService.intVal("noshow_block_days", 7);
        LocalDateTime cutoff = now.minusMinutes(grace);
        List<Booking> list = bookingMapper.selectList(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getStatus, 1).lt(Booking::getStartTime, cutoff));
        int added = 0;
        for (Booking b : list) {
            b.setStatus(5);
            b.setCancelReason("超时未到店核销，系统自动标记爽约");
            b.setUpdatedAt(now);
            bookingMapper.updateById(b);
            slotMapper.delete(new LambdaQueryWrapper<BookingSlot>().eq(BookingSlot::getBookingId, b.getId()));
            Room room = roomMapper.selectById(b.getRoomId());
            String roomName = room == null ? "包厢" : room.getRoomName();

            Member m = memberMapper.selectById(b.getMemberId());
            int count = 0;
            boolean restricted = false;
            LocalDateTime until = null;
            if (m != null) {
                count = (m.getNoShowCount() == null ? 0 : m.getNoShowCount()) + 1;
                m.setNoShowCount(count);
                if (limit > 0 && count >= limit) {
                    until = now.plusDays(blockDays);
                    m.setBlacklistUntil(until);
                    restricted = true;
                }
                memberMapper.updateById(m);
            }
            String limitTip = restricted
                    ? "已达到爽约限制次数，账号在 " + until.format(MDHM) + " 前无法预订包厢，请联系门店解除。"
                    : (limit > 0 ? "累计爽约达到 " + limit + " 次将限制预订 " + blockDays + " 天。" : "");
            String content = "您预订的「" + roomName + "」超过开场保留时间（" + grace + " 分钟）仍未到店核销，订单已标记为爽约并释放包厢，已付费用按退改规则不予退还。当前累计爽约 " + count + " 次。" + limitTip;
            boolean ok = notificationService.notifyOnce("MEMBER", b.getMemberId(), "NO_SHOW", "订厢已爽约",
                    content, "noshow_" + b.getId(), "BOOKING", b.getId());
            if (ok) added++;
            if (restricted) {
                boolean ok2 = notificationService.notifyOnce("MEMBER", b.getMemberId(), "NO_SHOW_LIMIT", "预订功能受限",
                        "因累计爽约达到 " + limit + " 次，您的账号在 " + until.format(MDHM) + " 前无法预订包厢（已付费用不退），如有异议请联系门店处理。",
                        "noshowlimit_" + b.getId(), "BOOKING", b.getId());
                if (ok2) added++;
            }
            logService.log(null, "AUTO_NO_SHOW", "BOOKING", b.getId(),
                    "超过开场保留 " + grace + " 分钟未核销，自动标记爽约「" + roomName + "」；会员累计爽约 " + count + " 次"
                            + (restricted ? "，限制预订至 " + until.format(MDHM) : ""));
        }
        return added;
    }

    /** 开场前 N 分钟提醒已支付未核销的订厢 */
    public int startRemind() {
        LocalDateTime now = LocalDateTime.now();
        int minutes = sysConfigService.intVal("start_remind_minutes", 30);
        LocalDateTime upper = now.plusMinutes(minutes);
        List<Booking> list = bookingMapper.selectList(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getStatus, 1).ge(Booking::getStartTime, now).le(Booking::getStartTime, upper));
        int added = 0;
        for (Booking b : list) {
            Room room = roomMapper.selectById(b.getRoomId());
            String roomName = room == null ? "包厢" : room.getRoomName();
            String content = "您预订的「" + roomName + "」将于 " + b.getStartTime().format(HM)
                    + " 开场，请准时到店，入场码：" + b.getEntryCode() + "。";
            boolean ok = notificationService.notifyOnce("MEMBER", b.getMemberId(), "START_REMIND", "开场提醒", content, "start_" + b.getId(), "BOOKING", b.getId());
            if (ok) added++;
        }
        return added;
    }

    /** 距预计释放时间 N 分钟内向顾客与店员发送释放提醒 */
    public int releaseRemind() {
        LocalDateTime now = LocalDateTime.now();
        int minutes = sysConfigService.intVal("release_remind_minutes", 15);
        LocalDateTime upper = now.plusMinutes(minutes);
        List<UsageSession> list = sessionMapper.selectList(new LambdaQueryWrapper<UsageSession>()
                .in(UsageSession::getStatus, 1, 2)
                .ge(UsageSession::getExpectedReleaseTime, now)
                .le(UsageSession::getExpectedReleaseTime, upper));
        int added = 0;
        for (UsageSession s : list) {
            Room room = roomMapper.selectById(s.getRoomId());
            Member m = memberMapper.selectById(s.getMemberId());
            String roomName = room == null ? "包厢" : room.getRoomName();
            String memberName = m == null ? "顾客" : m.getNickname();
            String time = s.getExpectedReleaseTime().format(HM);
            String stamp = s.getId() + "_" + s.getExpectedReleaseTime().format(DateTimeFormatter.ofPattern("yyyyMMddHHmm"));
            boolean a = notificationService.notifyOnce("MEMBER", s.getMemberId(), "RELEASE_REMIND", "释放提醒",
                    "您在「" + roomName + "」的使用时间预计 " + time + " 到点，如需继续使用请及时续时，否则超时将按规则计费。", "release_m_" + stamp, "BOOKING", s.getBookingId());
            boolean b = notificationService.notifyOnce("STAFF", 0L, "RELEASE_REMIND", "释放提醒",
                    "顾客「" + memberName + "」的「" + roomName + "」预计 " + time + " 释放，请留意续时或退厢。", "release_s_" + stamp, "BOOKING", s.getBookingId());
            if (a) added++;
            if (b) added++;
        }
        return added;
    }

    /** 超过预计释放时间仍未退厢：自动标记为超时并通知顾客与店员 */
    public int overtimeCheck() {
        LocalDateTime now = LocalDateTime.now();
        List<UsageSession> list = sessionMapper.selectList(new LambdaQueryWrapper<UsageSession>()
                .in(UsageSession::getStatus, 1, 2).lt(UsageSession::getExpectedReleaseTime, now));
        int added = 0;
        for (UsageSession s : list) {
            s.setStatus(5);
            s.setUpdatedAt(now);
            sessionMapper.updateById(s);
            SessionEvent e = new SessionEvent();
            e.setSessionId(s.getId());
            e.setEventType("OVERTIME");
            e.setEventTime(now);
            e.setFromRoomId(s.getRoomId());
            e.setToRoomId(s.getRoomId());
            e.setRemark("超过预计释放时间，系统自动标记超时");
            eventMapper.insert(e);

            Room room = roomMapper.selectById(s.getRoomId());
            Member m = memberMapper.selectById(s.getMemberId());
            String roomName = room == null ? "包厢" : room.getRoomName();
            String memberName = m == null ? "顾客" : m.getNickname();
            boolean a = notificationService.notifyOnce("MEMBER", s.getMemberId(), "OVERTIME", "超时提醒",
                    "您在「" + roomName + "」的预订时间已到，当前已按超时计费，请尽快办理续时或退厢结算。", "overtime_m_" + s.getId(), "BOOKING", s.getBookingId());
            boolean b = notificationService.notifyOnce("STAFF", 0L, "OVERTIME", "超时占用提醒",
                    "顾客「" + memberName + "」在「" + roomName + "」已超过预计释放时间，请及时处理。", "overtime_s_" + s.getId(), "BOOKING", s.getBookingId());
            if (a) added++;
            if (b) added++;
        }
        return added;
    }

    /** 存茶临期（30 天内）或已过期提醒，每位会员每罐每天提醒一次 */
    public int teaExpireRemind() {
        LocalDate today = LocalDate.now();
        LocalDate limit = today.plusDays(30);
        List<TeaStorage> list = teaStorageMapper.selectList(new LambdaQueryWrapper<TeaStorage>()
                .eq(TeaStorage::getStatus, 1).le(TeaStorage::getExpireDate, limit));
        int added = 0;
        for (TeaStorage t : list) {
            long days = ChronoUnit.DAYS.between(today, t.getExpireDate());
            String title = days < 0 ? "存茶已过期提醒" : "存茶临期提醒";
            String content = "您寄存的「" + t.getTeaName() + "」（罐号 " + t.getCanNo() + "）到期日期为 " + t.getExpireDate()
                    + (days < 0 ? "，已过期 " + Math.abs(days) + " 天" : "，还剩 " + days + " 天")
                    + "，当前剩余 " + t.getRemainingGrams() + " 克，请及时到店取用或办理续存。";
            boolean ok = notificationService.notifyOnce("MEMBER", t.getMemberId(), "TEA_EXPIRE", title, content, "tea_" + t.getId() + "_" + today, "TEA", t.getId());
            if (ok) added++;
        }
        return added;
    }
}
