package com.tearoom.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 演示用短信通道：不真正发送短信，仅在后端日志中记录验证码。
 * 验证码同时通过接口的 devCode 字段返回给前端（仅 mock-enabled=true 时）用于本地演示。
 */
@Slf4j
@Component
public class MockSmsSender implements SmsSender {
    @Override
    public void send(String phone, String scene, String code, int ttlSeconds) {
        log.info("[MockSms] scene={} phone={} code={} ({} 秒内有效)", scene, mask(phone), code, ttlSeconds);
    }

    public static String mask(String phone) {
        if (phone == null || phone.length() < 7) return "****";
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}
