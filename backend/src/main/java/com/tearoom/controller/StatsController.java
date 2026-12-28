package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.BizException;
import com.tearoom.common.Result;
import com.tearoom.service.StatsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/stats")
@RequiredArgsConstructor
public class StatsController {
    private final StatsService statsService;

    @GetMapping("/overview")
    public Result<Map<String, Object>> overview(@RequestParam(required = false) String from,
                                                @RequestParam(required = false) String to) {
        if (AuthContext.get().isCustomer()) throw new BizException(403, "仅员工可查看营业统计");
        return Result.ok(statsService.overview(from, to));
    }
}
