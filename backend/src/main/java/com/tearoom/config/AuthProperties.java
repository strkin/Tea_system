package com.tearoom.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 登录会话与登录保护配置（生产可按环境变量调整）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "auth")
public class AuthProperties {
    /** 登录 token 有效期（天），每次访问自动续期 */
    private int tokenTtlDays = 7;
    /** 连续登录失败次数上限 */
    private int loginMaxFailures = 5;
    /** 达到失败上限后的临时锁定时长（分钟） */
    private int loginLockMinutes = 15;
}
