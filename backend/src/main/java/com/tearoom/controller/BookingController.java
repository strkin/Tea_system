package com.tearoom.controller;

import com.tearoom.common.*;
import com.tearoom.entity.Booking;
import com.tearoom.entity.Room;
import com.tearoom.mapper.BookingMapper;
import com.tearoom.service.BookingService;
import com.tearoom.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/bookings")
@RequiredArgsConstructor
public class BookingController {
    private final BookingService bookingService;
    private final BookingMapper bookingMapper;
    private final PaymentService paymentService;

    @GetMapping("/available")
    public Result<List<Room>> available(@RequestParam String start, @RequestParam String end) {
        return Result.ok(bookingService.availableRooms(Dates.parse(start), Dates.parse(end)));
    }

    @PostMapping("/quote")
    public Result<Map<String, Object>> quote(@RequestBody Map<String, Object> body) {
        Long roomId = Params.toLong(body.get("roomId"));
        Long memberId = AuthContext.get().isCustomer() ? AuthContext.get().memberId() : Params.toLong(body.get("memberId"));
        return Result.ok(bookingService.quote(roomId, Dates.parse(String.valueOf(body.get("startTime"))),
                Dates.parse(String.valueOf(body.get("endTime"))), Params.toBool(body.get("usePackage")), memberId));
    }

    @PostMapping
    public Result<Booking> create(@RequestBody Map<String, Object> body) {
        return Result.ok(bookingService.create(AuthContext.get(), body));
    }

    @GetMapping
    public Result<List<Booking>> list(@RequestParam(required = false) Integer status) {
        return Result.ok(bookingService.list(AuthContext.get(), status));
    }

    @PostMapping("/{id}/pay")
    public Result<Booking> pay(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        String method = body == null || body.get("payMethod") == null ? "ONLINE"
                : String.valueOf(body.get("payMethod")).trim().toUpperCase();
        LoginUser user = AuthContext.get();
        // 员工在运营台代客收款/余额支付保持原流程；顾客网页端在线支付统一走支付单（生成支付记录、退款可追踪）
        if (!user.isCustomer() || "WALLET".equals(method)) {
            return Result.ok(bookingService.pay(id, method, user));
        }
        if (!Boolean.TRUE.equals(paymentService.config().get("mock"))) {
            throw new BizException("当前支付通道不支持网页端在线支付，请使用微信小程序支付或选择储值余额支付");
        }
        Map<String, Object> order = paymentService.createOrder(user,
                Map.of("bizType", "BOOKING", "bizId", id, "channel", "NATIVE"));
        paymentService.mockPay(user, String.valueOf(order.get("payNo")));
        return Result.ok(bookingService.enrichOne(bookingMapper.selectById(id)));
    }

    @PostMapping("/{id}/reschedule")
    public Result<Map<String, Object>> reschedule(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return Result.ok(bookingService.reschedule(id, body, AuthContext.get()));
    }

    @PostMapping("/{id}/cancel")
    public Result<Map<String, Object>> cancel(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
        return Result.ok(bookingService.cancel(id, reason, AuthContext.get()));
    }
}
