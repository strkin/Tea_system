package com.tearoom.pay;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 默认支付通道：本地模拟支付（不接入任何真实支付系统，不产生真实资金流）。
 * 流程与真实通道保持一致：创建支付单 → 调起/确认支付 → 支付成功幂等履约 → 退款。
 * 这是当前项目唯一启用的支付实现；真实支付通道只需新增 {@link PaymentGateway} 实现并切换 {@code payment.provider}。
 */
@Component
@ConditionalOnProperty(name = "payment.provider", havingValue = "mock", matchIfMissing = true)
public class MockPaymentGateway implements PaymentGateway {

    @Override
    public String provider() {
        return "MOCK";
    }

    @Override
    public boolean mock() {
        return true;
    }

    @Override
    public List<String> channels() {
        return List.of("JSAPI", "NATIVE");
    }

    /** 模拟退款即时成功，退款单号带 MOCK 前缀便于与真实通道区分 */
    @Override
    public RefundResult refund(RefundRequest request) {
        return new RefundResult("SUCCESS", "MOCK" + request.refundNo());
    }
}
