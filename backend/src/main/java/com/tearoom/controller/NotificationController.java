package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.BizException;
import com.tearoom.common.Result;
import com.tearoom.entity.Notification;
import com.tearoom.service.ChatService;
import com.tearoom.service.NotificationService;
import com.tearoom.service.NotifyScheduler;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {
    private final NotificationService notificationService;
    private final NotifyScheduler notifyScheduler;
    private final ChatService chatService;

    @GetMapping
    public Result<List<Notification>> list() {
        return Result.ok(notificationService.list(AuthContext.get()));
    }

    /** 会话列表：同一订厢单 / 同一罐存茶 / 账户相关消息聚合为一个会话 */
    @GetMapping("/conversations")
    public Result<List<Map<String, Object>>> conversations() {
        return Result.ok(notificationService.conversations(AuthContext.get()));
    }

    /** 会话详情：返回该会话的全部消息，并自动标为已读 */
    @GetMapping("/conversation")
    public Result<Map<String, Object>> conversation(@RequestParam String bizType, @RequestParam Long bizId) {
        return Result.ok(notificationService.conversation(AuthContext.get(), bizType, bizId));
    }

    @GetMapping("/unread-count")
    public Result<Map<String, Object>> unreadCount() {
        Map<String, Object> res = new LinkedHashMap<>();
        // 未读角标 = 系统通知未读 + 客服/同事会话未读
        res.put("count", notificationService.unreadCount(AuthContext.get()) + chatService.unreadCount(AuthContext.get()));
        return Result.ok(res);
    }

    @PostMapping("/{id}/read")
    public Result<Void> read(@PathVariable Long id) {
        notificationService.markRead(id, AuthContext.get());
        return Result.ok();
    }

    @PostMapping("/read-all")
    public Result<Void> readAll() {
        notificationService.markAllRead(AuthContext.get());
        return Result.ok();
    }

    /** 手动触发一轮定时检查（开场提醒 / 释放提醒 / 超时检测 / 存茶临期），便于演示与测试 */
    @PostMapping("/run-tasks")
    public Result<Map<String, Object>> runTasks() {
        if (AuthContext.get().isCustomer()) throw new BizException(403, "仅员工可触发");
        return Result.ok(notifyScheduler.runAll());
    }
}
