package com.tearoom.common;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

public class Dates {
    private static final List<DateTimeFormatter> FORMATTERS = new ArrayList<>();
    static {
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));
    }

    public static LocalDateTime parse(String s) {
        if (s == null || s.isBlank()) return null;
        String t = s.trim().replace('T', ' ');
        for (DateTimeFormatter f : FORMATTERS) {
            try { return LocalDateTime.parse(s.trim(), f); } catch (DateTimeParseException ignored) {}
        }
        // 可能是带毫秒的 ISO
        try { return LocalDateTime.parse(s.trim()); } catch (Exception ignored) {}
        throw new BizException("时间格式不正确：" + s);
    }

    public static LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDate.parse(s.trim()); } catch (Exception e) { throw new BizException("日期格式不正确：" + s); }
    }

    /** 向下取整到 30 分钟 */
    public static LocalDateTime floor30(LocalDateTime t) {
        int m = t.getMinute() >= 30 ? 30 : 0;
        return t.withMinute(m).withSecond(0).withNano(0);
    }

    /** 向上取整到 30 分钟 */
    public static LocalDateTime ceil30(LocalDateTime t) {
        LocalDateTime f = floor30(t);
        return f.equals(t.withSecond(0).withNano(0)) ? f : f.plusMinutes(30);
    }

    public static int minutesBetween(LocalDateTime a, LocalDateTime b) {
        long sec = java.time.Duration.between(a, b).getSeconds();
        if (sec <= 0) return 0;
        return (int) ((sec + 59) / 60);
    }
}
