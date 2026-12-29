package com.tearoom.service;

/**
 * 短信发送通道抽象：接入真实短信服务（阿里云/腾讯云等）时实现该接口并替换 MockSmsSender。
 */
public interface SmsSender {
    void send(String phone, String scene, String code, int ttlSeconds);
}
