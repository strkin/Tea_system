package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.common.Result;
import com.tearoom.entity.MessageAudit;
import com.tearoom.service.ContentAuditService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/audit")
@RequiredArgsConstructor
public class AuditController {
    private final ContentAuditService contentAuditService;

    /** 消息审核拦截记录（仅店长可查看） */
    @GetMapping("/messages")
    public Result<List<MessageAudit>> messages(@RequestParam(required = false) Integer limit) {
        LoginUser u = AuthContext.get();
        if (userNotManager(u)) throw new BizException(403, "仅店长可查看消息审核记录");
        return Result.ok(contentAuditService.recent(limit));
    }

    private static boolean userNotManager(LoginUser u) {
        return u.isCustomer() || !u.isManager();
    }
}
