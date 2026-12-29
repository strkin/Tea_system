package com.tearoom.service;

import com.tearoom.common.BizException;
import com.tearoom.config.SmsProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 手机验证码服务（基于 Redis）：
 * - key: sms:code:{scene}:{phone}     6 位验证码，TTL 默认 5 分钟
 * - key: sms:attempts:{scene}:{phone} 连续错误次数，达到上限后作废验证码
 * - key: sms:limit:{scene}:{phone}    重发间隔限制，默认 60 秒
 * 校验成功后验证码立即删除（一次性使用）。
 */
@Service
@RequiredArgsConstructor
public class SmsCodeService {
    public static final String SCENE_REGISTER = "REGISTER";
    public static final String SCENE_RESET = "RESET";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final StringRedisTemplate redis;
    private final SmsProperties props;
    private final SmsSender smsSender;

    public String normalizeScene(String scene) {
        String s = scene == null ? "" : scene.trim().toUpperCase();
        if (!SCENE_REGISTER.equals(s) && !SCENE_RESET.equals(s)) throw new BizException("不支持的验证码场景");
        return s;
    }

    public static void validatePhone(String phone) {
        if (phone == null || !phone.matches("^1[3-9]\\d{9}$")) throw new BizException("请输入正确的 11 位手机号");
    }

    public Map<String, Object> send(String phone, String scene) {
        if (!props.isMockEnabled()) {
            throw new BizException("短信通道尚未配置，暂时无法发送验证码，请联系门店");
        }
        String codeKey = codeKey(scene, phone);
        String limitKey = limitKey(scene, phone);
        String attemptsKey = attemptsKey(scene, phone);
        Boolean allowed;
        try {
            allowed = redis.opsForValue().setIfAbsent(limitKey, "1", Duration.ofSeconds(props.getResendSeconds()));
        } catch (Exception e) {
            throw new BizException(503, "验证码服务不可用，请检查 Redis 是否启动");
        }
        if (!Boolean.TRUE.equals(allowed)) {
            Long ttl = null;
            try { ttl = redis.getExpire(limitKey); } catch (Exception ignored) {}
            long wait = ttl == null || ttl < 1 ? props.getResendSeconds() : ttl;
            throw new BizException("验证码发送过于频繁，请 " + wait + " 秒后再试");
        }
        String code = String.format("%06d", RANDOM.nextInt(1000000));
        try {
            redis.opsForValue().set(codeKey, code, Duration.ofSeconds(props.getCodeTtlSeconds()));
            redis.delete(attemptsKey);
        } catch (Exception e) {
            try { redis.delete(limitKey); } catch (Exception ignored) {}
            throw new BizException(503, "验证码服务不可用，请检查 Redis 是否启动");
        }
        smsSender.send(phone, scene, code, props.getCodeTtlSeconds());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("mock", true);
        res.put("devCode", code);
        res.put("expiresIn", props.getCodeTtlSeconds());
        res.put("resendAfter", props.getResendSeconds());
        res.put("scene", scene);
        return res;
    }

    public void verify(String phone, String scene, String code) {
        if (code == null || !code.trim().matches("^\\d{6}$")) throw new BizException("请输入 6 位数字验证码");
        String codeKey = codeKey(scene, phone);
        String attemptsKey = attemptsKey(scene, phone);
        String saved;
        try {
            saved = redis.opsForValue().get(codeKey);
        } catch (Exception e) {
            throw new BizException(503, "验证码服务不可用，请检查 Redis 是否启动");
        }
        if (saved == null) throw new BizException("验证码已失效或不存在，请重新获取");
        if (!saved.equals(code.trim())) {
            Long attempts = null;
            try {
                attempts = redis.opsForValue().increment(attemptsKey);
                redis.expire(attemptsKey, Duration.ofSeconds(props.getCodeTtlSeconds()));
            } catch (Exception ignored) {}
            int max = props.getMaxAttempts();
            if (attempts != null && attempts >= max) {
                try { redis.delete(codeKey); redis.delete(attemptsKey); } catch (Exception ignored) {}
                throw new BizException("验证码错误次数过多，请重新获取");
            }
            long left = attempts == null ? Math.max(max - 1, 1) : Math.max(max - attempts, 1);
            throw new BizException("验证码不正确，还可尝试 " + left + " 次");
        }
        try {
            redis.delete(codeKey);
            redis.delete(attemptsKey);
        } catch (Exception ignored) {}
    }

    private static String codeKey(String scene, String phone) { return "sms:code:" + scene + ":" + phone; }
    private static String attemptsKey(String scene, String phone) { return "sms:attempts:" + scene + ":" + phone; }
    private static String limitKey(String scene, String phone) { return "sms:limit:" + scene + ":" + phone; }
}
