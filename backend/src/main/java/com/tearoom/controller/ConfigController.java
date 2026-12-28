package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.BizException;
import com.tearoom.common.Result;
import com.tearoom.entity.SysConfig;
import com.tearoom.service.SysConfigService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/config")
@RequiredArgsConstructor
public class ConfigController {
    private final SysConfigService sysConfigService;

    /** 运营规则列表：员工可查看，用于界面展示与解释 */
    @GetMapping
    public Result<List<SysConfig>> list() {
        if (AuthContext.get().isCustomer()) throw new BizException(403, "仅员工可查看运营规则");
        return Result.ok(sysConfigService.list());
    }

    /** 修改运营规则：仅店长可操作 */
    @PutMapping
    public Result<List<SysConfig>> update(@RequestBody Map<String, Object> body) {
        if (!AuthContext.get().isManager()) throw new BizException(403, "仅店长可修改运营规则");
        return Result.ok(sysConfigService.update(body, AuthContext.get()));
    }
}
