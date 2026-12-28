package com.tearoom.common;

import java.math.BigDecimal;
import java.time.LocalTime;

public class Params {
    public static Long toLong(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        if (o instanceof Number n) return n.longValue();
        return Long.parseLong(String.valueOf(o).trim());
    }

    public static Integer toInt(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        if (o instanceof Number n) return n.intValue();
        return Integer.parseInt(String.valueOf(o).trim());
    }

    public static BigDecimal toDec(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        if (o instanceof BigDecimal b) return b;
        return new BigDecimal(String.valueOf(o).trim());
    }

    public static boolean toBool(Object o) {
        if (o == null) return false;
        if (o instanceof Boolean b) return b;
        return "true".equalsIgnoreCase(String.valueOf(o)) || "1".equals(String.valueOf(o));
    }

    public static LocalTime toTime(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        if (s.length() == 5) s = s + ":00";
        try { return LocalTime.parse(s); } catch (Exception e) { throw new BizException("时间格式不正确：" + o); }
    }
}
