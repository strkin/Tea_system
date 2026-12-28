package com.tearoom.common;

public class AuthContext {
    private static final ThreadLocal<LoginUser> HOLDER = new ThreadLocal<>();

    public static void set(LoginUser u) { HOLDER.set(u); }
    public static LoginUser get() {
        LoginUser u = HOLDER.get();
        if (u == null) throw new BizException(401, "未登录或登录已失效");
        return u;
    }
    public static LoginUser getOrNull() { return HOLDER.get(); }
    public static void clear() { HOLDER.remove(); }
}
