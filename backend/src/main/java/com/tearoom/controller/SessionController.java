package com.tearoom.controller;

import com.tearoom.common.*;
import com.tearoom.entity.Bill;
import com.tearoom.entity.SessionEvent;
import com.tearoom.entity.UsageSession;
import com.tearoom.service.BookingService;
import com.tearoom.service.SessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class SessionController {
    private final SessionService sessionService;
    private final BookingService bookingService;

    @PostMapping("/sessions/checkin")
    public Result<UsageSession> checkin(@RequestBody Map<String, Object> body) {
        Long bookingId = Params.toLong(body.get("bookingId"));
        LocalDateTime t = Dates.parse(body.get("checkinTime") == null ? null : String.valueOf(body.get("checkinTime")));
        return Result.ok(sessionService.checkin(bookingId, t, AuthContext.get()));
    }

    @GetMapping("/sessions/active")
    public Result<List<UsageSession>> active() {
        LoginUser u = AuthContext.get();
        List<UsageSession> list = sessionService.activeSessions();
        if (u.isCustomer()) {
            list = list.stream().filter(s -> java.util.Objects.equals(s.getMemberId(), u.memberId())).collect(java.util.stream.Collectors.toList());
        }
        return Result.ok(list);
    }

    @GetMapping("/sessions/{id}/extend-info")
    public Result<Map<String, Object>> extendInfo(@PathVariable Long id) {
        return Result.ok(sessionService.extendInfo(id));
    }

    /** 实时计费预估：按指定时间（默认当前时间）预估已产生的费用，与退厢结算同一套计费口径 */
    @GetMapping("/sessions/{id}/estimate")
    public Result<Map<String, Object>> estimate(@PathVariable Long id, @RequestParam(required = false) String at) {
        return Result.ok(sessionService.estimate(id, Dates.parse(at), AuthContext.get()));
    }

    @PostMapping("/sessions/{id}/extend")
    public Result<Map<String, Object>> extend(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        return Result.ok(sessionService.extend(id, Params.toInt(body.get("minutes")), AuthContext.get()));
    }

    @PostMapping("/sessions/{id}/change-room")
    public Result<Map<String, Object>> changeRoom(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        Long target = Params.toLong(body.get("targetRoomId"));
        LocalDateTime sw = Dates.parse(body.get("switchTime") == null ? null : String.valueOf(body.get("switchTime")));
        return Result.ok(sessionService.changeRoom(id, target, sw, AuthContext.get()));
    }

    @PostMapping("/sessions/{id}/leave")
    public Result<UsageSession> leave(@PathVariable Long id) {
        return Result.ok(sessionService.leave(id, AuthContext.get()));
    }

    @PostMapping("/sessions/{id}/return")
    public Result<UsageSession> returnBack(@PathVariable Long id) {
        return Result.ok(sessionService.returnBack(id, AuthContext.get()));
    }

    @PostMapping("/sessions/{id}/checkout")
    public Result<Bill> checkout(@PathVariable Long id, @RequestBody(required = false) Map<String, Object> body) {
        LocalDateTime end = body == null ? null : Dates.parse(body.get("endTime") == null ? null : String.valueOf(body.get("endTime")));
        String method = body == null || body.get("payMethod") == null ? "ONLINE" : String.valueOf(body.get("payMethod"));
        Long couponId = body == null ? null : Params.toLong(body.get("couponId"));
        java.math.BigDecimal manualDiscount = body == null ? null : Params.toDec(body.get("manualDiscount"));
        String adjustReason = body == null || body.get("adjustReason") == null ? null : String.valueOf(body.get("adjustReason"));
        return Result.ok(sessionService.checkout(id, end, method, couponId, manualDiscount, adjustReason, AuthContext.get()));
    }

    @GetMapping("/sessions/{id}/events")
    public Result<List<SessionEvent>> events(@PathVariable Long id) {
        return Result.ok(sessionService.events(id));
    }

    @GetMapping("/bills")
    public Result<List<Bill>> bills() {
        return Result.ok(sessionService.listBills(AuthContext.get()));
    }

    @GetMapping("/bills/{id}")
    public Result<Bill> bill(@PathVariable Long id) {
        return Result.ok(sessionService.billDetail(id, AuthContext.get()));
    }
}
