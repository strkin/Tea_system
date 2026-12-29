package com.tearoom.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 微信小程序登录与微信支付 v3 配置。
 * 所有敏感值通过环境变量注入，仓库中不保存任何真实密钥与证书。
 * 未配置支付参数且 mock-enabled=true 时，支付与登录自动进入本地模拟模式，便于开发演示。
 */
@Data
@Component
@ConfigurationProperties(prefix = "wechat")
public class WechatProperties {
    /** 小程序 AppID */
    private String appId = "";
    /** 小程序 AppSecret（仅用于 code2Session） */
    private String appSecret = "";
    /** 微信支付商户号 */
    private String mchId = "";
    /** APIv3 密钥（32 字节） */
    private String apiV3Key = "";
    /** 商户证书序列号 */
    private String merchantSerialNumber = "";
    /** 商户私钥 apiclient_key.pem 的磁盘路径 */
    private String privateKeyPath = "";
    /** 微信支付平台证书 PEM 的磁盘路径（用于回调验签） */
    private String platformCertPath = "";
    /** 支付结果回调地址，必须是公网可访问的 HTTPS 地址 */
    private String notifyUrl = "";
    private String payBaseUrl = "https://api.mch.weixin.qq.com";
    private String apiBaseUrl = "https://api.weixin.qq.com";
    /** 未配置真实参数时是否允许模拟支付 / 模拟微信登录 */
    private boolean mockEnabled = true;

    public boolean loginConfigured() {
        return notBlank(appId) && notBlank(appSecret);
    }

    public boolean payConfigured() {
        return notBlank(appId) && notBlank(mchId) && notBlank(apiV3Key)
                && notBlank(merchantSerialNumber) && notBlank(privateKeyPath) && notBlank(notifyUrl);
    }

    public boolean payModeMock() {
        return !payConfigured() && mockEnabled;
    }

    public boolean loginModeMock() {
        return !loginConfigured() && mockEnabled;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
