package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.BizException;
import com.tearoom.common.Result;
import com.tearoom.entity.OperationLog;
import com.tearoom.service.OperationLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/logs")
@RequiredArgsConstructor
public class LogController {
    private final OperationLogService logService;

    @GetMapping
    public Result<List<OperationLog>> list(@RequestParam(required = false, defaultValue = "30") Integer limit) {
        if (!AuthContext.get().isManager()) throw new BizException(403, "仅店长可查看操作日志");
        return Result.ok(logService.list(limit == null ? 30 : limit));
    }
}
