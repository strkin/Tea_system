package com.tearoom.controller;

import com.tearoom.common.*;
import com.tearoom.entity.TeaStorage;
import com.tearoom.entity.TeaUsage;
import com.tearoom.service.TeaService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tea")
@RequiredArgsConstructor
public class TeaController {
    private final TeaService teaService;

    private void requireStaff() {
        if (AuthContext.get().isCustomer()) throw new BizException(403, "仅店员或店长可操作");
    }

    @GetMapping
    public Result<List<TeaStorage>> list() {
        return Result.ok(teaService.list(AuthContext.get()));
    }

    @GetMapping("/reminders")
    public Result<List<TeaStorage>> reminders() {
        return Result.ok(teaService.reminders(AuthContext.get()));
    }

    @PostMapping
    public Result<TeaStorage> add(@RequestBody Map<String, Object> body) {
        requireStaff();
        return Result.ok(teaService.add(body, AuthContext.get().id()));
    }

    @PostMapping("/{id}/consume")
    public Result<TeaStorage> consume(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        requireStaff();
        BigDecimal grams = Params.toDec(body.get("grams"));
        Long sessionId = Params.toLong(body.get("sessionId"));
        String remark = body.get("remark") == null ? null : String.valueOf(body.get("remark"));
        return Result.ok(teaService.consume(id, grams, sessionId, AuthContext.get(), remark));
    }

    @GetMapping("/{id}/usages")
    public Result<List<TeaUsage>> usages(@PathVariable Long id) {
        return Result.ok(teaService.usages(id, AuthContext.get()));
    }
}
