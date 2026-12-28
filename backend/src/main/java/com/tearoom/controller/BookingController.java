package com.tearoom.controller;

import com.tearoom.common.*;
import com.tearoom.entity.Booking;
import com.tearoom.entity.Room;
import com.tearoom.service.BookingService;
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
        String method = body == null || body.get("payMethod") == null ? "ONLINE" : String.valueOf(body.get("payMethod"));
        return Result.ok(bookingService.pay(id, method, AuthContext.get()));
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
