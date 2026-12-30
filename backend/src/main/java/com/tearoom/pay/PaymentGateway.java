package com.tearoom.pay;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 支付通道扩展接口（预留真实支付接入点）。
 * <p>
 * 业务层（{@code PaymentService}）、支付单/退款单表、接口协议与小程序端只依赖本接口，不感知具体支付服务商：
 * <ul>
 *   <li>默认实现：{@link MockPaymentGateway}（本地模拟支付，不产生真实资金流）；</li>
 *   <li>接入真实支付时：新增一个实现类并注册为 Spring Bean（例如 {@code WechatPaymentGateway}、{@code AlipayGateway}），
 *       实现下单、查单、关单、退款、回调验签解密、前端调起参数等方法，然后把 {@code payment.provider} 切到对应通道即可，
 *       无需改动 {@link com.tearoom.service.PaymentService}、{@code PaymentController}、数据库表与前端调用方式。</li>
 * </ul>
 * 接入真实支付时的回调处理：在 Controller 中暴露回调地址（并加入 {@code AuthInterceptor} 白名单），
 * 验签解密后交给 {@link #parseNotify(Map, String)} 解析，再调用
 * {@code PaymentSuccessService.complete(...)} 完成幂等履约、必要时调用 {@code PaymentService} 处理退款结果。
 */
public interface PaymentGateway {

    /** 通道标识，如 MOCK（模拟）、WECHAT、ALIPAY；会作为 /api/pay/config 与支付单的 mode 返回 */
    String provider();

    /** 是否为模拟通道：true 时允许调用 /mock-pay 且无需真实商户参数 */
    boolean mock();

    /** 支持的支付渠道，如 JSAPI（小程序支付）、NATIVE（扫码支付） */
    List<String> channels();

    /** 是否支持异步支付结果回调（真实通道返回 true；模拟通道为 false） */
    default boolean supportsNotify() {
        return false;
    }

    /**
     * 预下单：向支付服务商创建交易。
     * 返回值会写入支付单：{@code prepayId}（如小程序 prepay_id）、{@code codeUrl}（如扫码支付二维码链接）；
     * 模拟通道无需预下单，返回空 Map 即可。
     */
    default Map<String, String> prepay(PayRequest request) {
        return Map.of();
    }

    /**
     * 主动查单（补单）：返回 null 表示不查询或暂无结果（模拟通道返回 null）。
     * 返回 SUCCESS 时业务层会校验金额并完成履约；返回 CLOSED 时关闭本地待支付单。
     */
    default PayResult query(String payNo) {
        return null;
    }

    /** 关闭未支付的交易（取消订厢 / 改约导致金额变化时调用）；模拟通道无需处理 */
    default void close(String payNo) {
    }

    /** 退款：返回通道退款结果（SUCCESS / PROCESSING / FAILED 及通道退款单号） */
    RefundResult refund(RefundRequest request);

    /**
     * 前端调起支付所需参数（如微信小程序 wx.requestPayment 的 timeStamp / nonceStr / package / signType / paySign）。
     * 模拟通道返回 null；真实通道在支付单仍为 PENDING 时返回非空参数，前端据 {code mock=false} 与 payParams 调起支付。
     */
    default Map<String, Object> clientPayParams(PaymentCredentials credentials) {
        return null;
    }

    /**
     * 解析异步支付结果通知（验签、解密由实现类完成），返回统一的支付结果。
     * 当前仅预留：默认实现不支持回调，接入真实支付时在实现类中覆写，并在回调 Controller 中调用。
     */
    default PayResult parseNotify(Map<String, String> headers, String body) {
        throw new UnsupportedOperationException("当前支付通道不支持异步回调");
    }

    // ==================== 与具体支付商无关的数据结构 ====================

    /** 预下单请求 */
    record PayRequest(String payNo, String description, BigDecimal amount, String channel, String openid) {
    }

    /** 支付结果（查单 / 回调解析后的统一结构）；status 取值 SUCCESS / CLOSED / PENDING 等 */
    record PayResult(String status, String transactionId, BigDecimal paidAmount, String payerOpenid, LocalDateTime paidAt) {
        public boolean success() {
            return "SUCCESS".equalsIgnoreCase(status);
        }

        public boolean closed() {
            return "CLOSED".equalsIgnoreCase(status);
        }
    }

    /** 退款请求 */
    record RefundRequest(String payNo, String refundNo, BigDecimal paidAmount, BigDecimal refundAmount, String reason) {
    }

    /** 退款结果；status 取值 SUCCESS / PROCESSING / FAILED */
    record RefundResult(String status, String refundId) {
    }

    /** 支付单上保存的通道凭据（用于生成前端调起参数） */
    record PaymentCredentials(String payNo, String channel, String prepayId, String codeUrl) {
    }
}
