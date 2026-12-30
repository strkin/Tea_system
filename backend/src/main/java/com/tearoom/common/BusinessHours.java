package com.tearoom.common;

import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 店铺营业时间：每日 08:00–22:00。
 * 订厢、改约、可订查询只允许当天 08:00–22:00 内的时段（结束时间最晚 22:00，不可跨天）。
 */
public final class BusinessHours {
    public static final LocalTime OPEN = LocalTime.of(8, 0);
    public static final LocalTime CLOSE = LocalTime.of(22, 0);
    public static final String OPEN_TEXT = "08:00";
    public static final String CLOSE_TEXT = "22:00";
    public static final String TEXT = "每日 08:00–22:00";

    private BusinessHours() {
    }

    public static void requireBookingWindow(LocalDateTime start, LocalDateTime end) {
        if (start == null || end == null || !end.isAfter(start)) throw new BizException("请选择正确的起止时间");
        if (!start.toLocalDate().equals(end.toLocalDate())
                || start.toLocalTime().isBefore(OPEN)
                || end.toLocalTime().isAfter(CLOSE)) {
            throw new BizException("营业时间为每日 08:00–22:00，请在该时段内选择起止时间（不可跨天）");
        }
    }
}
