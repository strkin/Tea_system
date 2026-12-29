package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.BizException;
import com.tearoom.common.Result;
import com.tearoom.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 统一支付接口：
 * - GET  /api/pay/config                    支付/登录模式（公开，供小程序判断 mock 或微信模式）
 * - POST /api/pay/orders                    创建支付单（订厢 BOOKING / 充值 RECHARGE）
 * - GET  /api/pay/orders/{payNo}            查询支付单（真实模式下会主动向微信查单补单）
 * - POST /api/pay/orders/{payNo}/mock-pay   模拟支付成功（仅 mock 模式）
 * - POST /api/pay/orders/{payNo}/refund     店长退款
 * - POST /api/pay/notify/wechat             微信支付结果回调（验签 + 解密）
 */
@Slf4j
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

    /** 微信支付结果回调：返回微信要求的 JSON 结构，失败时返回非 200 让微信重试 */
    @PostMapping("/notify/wechat")
    public ResponseEntity<Map<String, Object>> wechatNotify(@RequestHeader Map<String, String> headers,
                                                            @RequestBody(required = false) String body) {
        Map<String, Object> res = new LinkedHashMap<>();
        try {
            paymentService.handleWechatNotify(headers, body == null ? "" : body);
            res.put("code", "SUCCESS");
            res.put("message", "成功");
            return ResponseEntity.ok(res);
        } catch (BizException e) {
            log.warn("微信支付回调处理失败：{}", e.getMessage());
            res.put("code", "FAIL");
            res.put("message", e.getMessage());
            int status = e.getCode() == 401 ? 401 : 500;
            return ResponseEntity.status(status).body(res);
        } catch (Exception e) {
            log.error("微信支付回调异常", e);
            res.put("code", "FAIL");
            res.put("message", "系统异常");
            return ResponseEntity.status(500).body(res);
        }
    }
}
