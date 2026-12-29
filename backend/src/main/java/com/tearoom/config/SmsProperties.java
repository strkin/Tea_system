package com.tearoom.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 手机验证码配置。
 * 当前仓库未接入第三方短信网关：mock-enabled=true（默认）时验证码以演示模式返回并自动填入，
 * 同时写入后端日志；接入真实短信通道时关闭 mock 并替换 SmsSender 实现。
 */
@Data
@Component
@ConfigurationProperties(prefix = "sms")
public class SmsProperties {
    private boolean mockEnabled = true;
    /** 验证码有效期（秒） */
    private int codeTtlSeconds = 300;
    /** 同一手机号同一场景重发间隔（秒） */
    private int resendSeconds = 60;
    /** 连续输错次数上限，达到后验证码作废 */
    private int maxAttempts = 5;
}
