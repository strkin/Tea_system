package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.Result;
import com.tearoom.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 统一支付接口（当前不接入真实支付系统，默认走 MockPaymentGateway 模拟通道）：
 * - GET  /api/pay/config                    支付通道与登录模式（公开，供小程序判断支付/登录方式）
 * - POST /api/pay/orders                    创建支付单（订厢 BOOKING / 充值 RECHARGE）
 * - GET  /api/pay/orders/{payNo}            查询支付单（真实通道预留主动查单补单；模拟通道直接返回本地状态）
 * - POST /api/pay/orders/{payNo}/mock-pay   模拟支付成功（仅模拟通道）
 * - POST /api/pay/orders/{payNo}/refund     店长退款（通过 PaymentGateway 转交具体通道）
 * <p>
 * 接入真实支付时：新增 PaymentGateway 实现并切换 payment.provider；如需异步回调，可在此类或新 Controller 中
 * 增加回调地址（加入 AuthInterceptor 白名单），验签解密后交给 PaymentGateway#parseNotify 并完成履约。
 */
@RestController
@RequestMapping("/api/pay")
@RequiredArgsConstructor
public class PaymentController {
    private final PaymentService paymentService;

    @GetMapping("/config")
    public Result<Map<String, Object>> config() {
        return Result.ok(paymentService.config());
    }

    @PostMapping("/orders")
    public Result<Map<String, Object>> create(@RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(paymentService.createOrder(AuthContext.get(), body));
    }

    @GetMapping("/orders/{payNo}")
    public Result<Map<String, Object>> detail(@PathVariable String payNo) {
        return Result.ok(paymentService.detail(AuthContext.get(), payNo));
    }

    @PostMapping("/orders/{payNo}/mock-pay")
    public Result<Map<String, Object>> mockPay(@PathVariable String payNo) {
        return Result.ok(paymentService.mockPay(AuthContext.get(), payNo));
    }

    @PostMapping("/orders/{payNo}/refund")
    public Result<Map<String, Object>> refund(@PathVariable String payNo,
                                              @RequestBody(required = false) Map<String, Object> body) {
        return Result.ok(paymentService.refund(AuthContext.get(), payNo, body));
    }
}
