package com.tearoom.common;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class TokenStore {
    private final Map<String, LoginUser> tokens = new ConcurrentHashMap<>();

    public String issue(LoginUser user) {
        String token = UUID.randomUUID().toString().replace("-", "");
        tokens.put(token, new LoginUser(user.id(), user.role(), user.name(), user.memberId(), token));
        return token;
    }

    public LoginUser get(String token) {
        return token == null ? null : tokens.get(token);
    }

    public void revoke(String token) {
        if (token != null) tokens.remove(token);
    }

    /** 密码重置后注销该会员的全部登录态 */
    public void revokeByMemberId(Long memberId) {
        if (memberId == null) return;
        tokens.entrySet().removeIf(e -> {
            LoginUser u = e.getValue();
            return "CUSTOMER".equals(u.role()) && Objects.equals(u.memberId(), memberId);
        });
    }
}
