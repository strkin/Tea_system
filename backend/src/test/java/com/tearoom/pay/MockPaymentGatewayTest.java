package com.tearoom.pay;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 默认模拟支付通道（PaymentGateway 默认实现）契约测试，同时验证真实支付扩展点的方法签名可用 */
class MockPaymentGatewayTest {

    private final MockPaymentGateway gateway = new MockPaymentGateway();

    @Test
    void mockGatewayDefaults() {
        assertEquals("MOCK", gateway.provider());
        assertTrue(gateway.mock());
        assertEquals(2, gateway.channels().size());
        assertTrue(gateway.channels().containsAll(java.util.List.of("JSAPI", "NATIVE")));
        assertFalse(gateway.supportsNotify());
    }

    @Test
    void mockGatewayPrepayQueryAndRefund() {
        // 模拟通道无需预下单、不主动查单、关单为空操作
        Map<String, String> prepay = gateway.prepay(new PaymentGateway.PayRequest(
                "P20261230000001", "测试订单", new BigDecimal("10.00"), "JSAPI", null));
        assertTrue(prepay.isEmpty());
        assertNull(gateway.query("P20261230000001"));
        assertDoesNotThrow(() -> gateway.close("P20261230000001"));
        assertNull(gateway.clientPayParams(new PaymentGateway.PaymentCredentials(
                "P20261230000001", "JSAPI", null, null)));

        // 模拟退款即时成功，退款单号带 MOCK 前缀
        PaymentGateway.RefundResult rr = gateway.refund(new PaymentGateway.RefundRequest(
                "P20261230000001", "R20261230000001", new BigDecimal("10.00"), new BigDecimal("5.00"), "测试退款"));
        assertEquals("SUCCESS", rr.status());
        assertEquals("MOCKR20261230000001", rr.refundId());
    }

    @Test
    void parseNotifyIsReservedForRealGateways() {
        PaymentGateway.PayResult result = new PaymentGateway.PayResult(
                "SUCCESS", "WX123", new BigDecimal("10.00"), "openid", null);
        assertTrue(result.success());
        assertFalse(result.closed());
        assertThrows(UnsupportedOperationException.class,
                () -> gateway.parseNotify(Map.of(), "{}"));
    }
}
