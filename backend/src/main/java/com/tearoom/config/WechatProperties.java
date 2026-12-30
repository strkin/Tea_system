package com.tearoom.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 微信小程序登录配置（仅用于 /api/auth/wx-login 的 code2Session）。
 * 支付不接入真实支付系统：支付通道由 {@code payment.provider} 选择，默认使用 MockPaymentGateway，
 * 真实支付接入点见 {@link com.tearoom.pay.PaymentGateway}。
 * 未配置 AppID/AppSecret 且 mock-enabled=true 时，小程序登录使用本地稳定设备码模拟 openid。
 */
@Data
@Component
@ConfigurationProperties(prefix = "wechat")
public class WechatProperties {
    /** 小程序 AppID（仅登录使用） */
    private String appId = "";
    /** 小程序 AppSecret（仅用于 code2Session） */
    private String appSecret = "";
    /** 微信开放平台 API 地址 */
    private String apiBaseUrl = "https://api.weixin.qq.com";
    /** 未配置真实登录参数时是否允许模拟登录 */
    private boolean mockEnabled = true;

    public boolean loginConfigured() {
        return notBlank(appId) && notBlank(appSecret);
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
