package com.tearoom.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tearoom.config.AuthProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 登录会话存储（Redis，带有效期）：
 * - token 保存在 Redis，后端重启不会导致全部用户掉线；
 * - 默认有效期 7 天（auth.token-ttl-days 可配置），每次访问自动续期；
 * - 退出登录删除当前 token；修改/重置密码时注销该账号全部会话。
 * key: auth:token:{token}
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TokenStore {
    private static final String PREFIX = "auth:token:";
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final AuthProperties props;

    private Duration ttl() {
        return Duration.ofDays(Math.max(1, props.getTokenTtlDays()));
    }

    public String issue(LoginUser user) {
        String token = UUID.randomUUID().toString().replace("-", "");
        LoginUser stored = new LoginUser(user.id(), user.role(), user.name(), user.memberId(), token);
        try {
            redis.opsForValue().set(PREFIX + token, objectMapper.writeValueAsString(stored), ttl());
        } catch (Exception e) {
            log.warn("写入登录会话失败：{}", e.getMessage());
            throw new BizException(503, "会话服务暂不可用，请检查 Redis 是否启动");
        }
        return token;
    }

    public LoginUser get(String token) {
        if (token == null || token.isBlank()) return null;
        try {
            String json = redis.opsForValue().get(PREFIX + token);
            if (json == null) return null;
            LoginUser user = objectMapper.readValue(json, LoginUser.class);
            // 滑动续期：活跃用户不会在使用中被强制下线
            redis.expire(PREFIX + token, ttl());
            return user;
        } catch (Exception e) {
            log.warn("读取登录会话失败：{}", e.getMessage());
            return null;
        }
    }

    public void revoke(String token) {
        if (token == null || token.isBlank()) return;
        try {
            redis.delete(PREFIX + token);
        } catch (Exception e) {
            log.warn("注销登录会话失败：{}", e.getMessage());
        }
    }

    /** 密码重置后注销该会员的全部登录态 */
    public void revokeByMemberId(Long memberId) {
        if (memberId == null) return;
        removeIf(u -> "CUSTOMER".equals(u.role()) && Objects.equals(u.memberId(), memberId));
    }

    /** 修改/重置密码后注销该员工的全部登录态 */
    public void revokeByStaffId(Long staffId) {
        if (staffId == null) return;
        removeIf(u -> !"CUSTOMER".equals(u.role()) && Objects.equals(u.id(), staffId));
    }

    private void removeIf(Predicate<LoginUser> predicate) {
        try {
            Set<String> keys = redis.keys(PREFIX + "*");
            if (keys == null || keys.isEmpty()) return;
            for (String key : keys) {
                String json = redis.opsForValue().get(key);
                if (json == null) continue;
                try {
                    LoginUser u = objectMapper.readValue(json, LoginUser.class);
                    if (predicate.test(u)) redis.delete(key);
                } catch (Exception ignored) {
                    // 单个损坏会话忽略，继续清理其他会话
                }
            }
        } catch (Exception e) {
            log.warn("批量注销登录会话失败：{}", e.getMessage());
        }
    }
}
