package com.tearoom.service;

import com.tearoom.common.BizException;
import com.tearoom.config.AuthProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Locale;

/**
 * 登录失败保护（Redis）：
 * - 同一账号连续失败达到上限（默认 5 次）后临时锁定（默认 15 分钟），防止暴力破解；
 * - 登录成功或通过短信/店长重置密码后清除失败记录与锁定。
 * key: auth:fail:{account} / auth:lock:{account}
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LoginAttemptService {
    private static final String FAIL_PREFIX = "auth:fail:";
    private static final String LOCK_PREFIX = "auth:lock:";
    private final StringRedisTemplate redis;
    private final AuthProperties props;

    private static String normalize(String account) {
        return account == null ? "" : account.trim().toLowerCase(Locale.ROOT);
    }

    public void checkNotLocked(String account) {
        String key = LOCK_PREFIX + normalize(account);
        try {
            Long ttl = redis.getExpire(key);
            if (ttl != null && ttl > 0) {
                long mins = (ttl + 59) / 60;
                throw new BizException("登录失败次数过多，账号已临时锁定，请 " + mins + " 分钟后再试");
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.warn("检查登录锁定状态失败：{}", e.getMessage());
            throw new BizException(503, "登录服务暂不可用，请稍后重试");
        }
    }

    /**
     * 记录一次登录失败并返回应抛出的业务异常（达到上限时同时写入锁定 key）。
     */
    public BizException onFailure(String account) {
        String a = normalize(account);
        String failKey = FAIL_PREFIX + a;
        String lockKey = LOCK_PREFIX + a;
        try {
            Long count = redis.opsForValue().increment(failKey);
            if (count == null) count = 1L;
            Duration lockTtl = Duration.ofMinutes(Math.max(1, props.getLoginLockMinutes()));
            if (count == 1L) redis.expire(failKey, lockTtl);
            int max = Math.max(1, props.getLoginMaxFailures());
            if (count >= max) {
                redis.opsForValue().set(lockKey, "1", lockTtl);
                redis.delete(failKey);
                return new BizException("连续登录失败 " + max + " 次，账号已临时锁定 "
                        + props.getLoginLockMinutes() + " 分钟，请稍后再试");
            }
            return new BizException("账号或密码错误，还可尝试 " + (max - count) + " 次");
        } catch (Exception e) {
            log.warn("记录登录失败次数异常：{}", e.getMessage());
            return new BizException(503, "登录服务暂不可用，请稍后重试");
        }
    }

    /** 登录成功：清除该账号的失败计数 */
    public void onSuccess(String account) {
        try {
            redis.delete(FAIL_PREFIX + normalize(account));
        } catch (Exception e) {
            log.warn("清除登录失败计数失败：{}", e.getMessage());
        }
    }

    /** 密码重置成功：清除失败计数与锁定状态 */
    public void clear(String account) {
        try {
            String a = normalize(account);
            redis.delete(FAIL_PREFIX + a);
            redis.delete(LOCK_PREFIX + a);
        } catch (Exception e) {
            log.warn("清除登录锁定失败：{}", e.getMessage());
        }
    }
}
