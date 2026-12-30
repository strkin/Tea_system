package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.Result;
import com.tearoom.service.StoreStatusService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 店铺营业状态与营业时间：顾客/员工可查看状态，仅店长可让店铺停业或恢复营业 */
@RestController
@RequestMapping("/api/store")
@RequiredArgsConstructor
public class StoreController {
    private final StoreStatusService storeStatusService;

    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        return Result.ok(storeStatusService.publicStatus());
    }

    /** body {resting: true|false, reason?}（兼容 {open: true|false}） */
    @PutMapping("/status")
    public Result<Map<String, Object>> update(@RequestBody(required = false) Map<String, Object> body) {
        boolean resting;
        if (body != null && body.get("resting") != null) {
            resting = "true".equalsIgnoreCase(String.valueOf(body.get("resting"))) || "1".equals(String.valueOf(body.get("resting")));
        } else if (body != null && body.get("open") != null) {
            boolean open = "true".equalsIgnoreCase(String.valueOf(body.get("open"))) || "1".equals(String.valueOf(body.get("open")));
            resting = !open;
        } else {
            resting = false;
        }
        String reason = body == null || body.get("reason") == null ? null : String.valueOf(body.get("reason"));
        return Result.ok(storeStatusService.update(AuthContext.get(), !resting, reason));
    }
}
