package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.Result;
import com.tearoom.service.ChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 客服会话接口：
 * - 顾客：POST /service 进入自己的客服会话；GET /conversations 查看自己的会话
 * - 员工：GET /conversations 查看全部顾客会话与自己的同事会话；POST /conversations 主动联系顾客或店员
 */
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {
    private final ChatService chatService;

    @GetMapping("/conversations")
    public Result<List<Map<String, Object>>> conversations() {
        return Result.ok(chatService.conversations(AuthContext.get()));
    }

    /** 顾客进入客服会话（不存在则创建） */
    @PostMapping("/service")
    public Result<Map<String, Object>> service() {
        return Result.ok(chatService.serviceConversation(AuthContext.get()));
    }

    /** 员工发起会话：{type: SERVICE, memberId} 联系顾客 / {type: INTERNAL, staffId} 联系店员 */
    @PostMapping("/conversations")
    public Result<Map<String, Object>> start(@RequestBody Map<String, Object> body) {
        return Result.ok(chatService.startConversation(AuthContext.get(), body));
    }

    @GetMapping("/conversations/{id}")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        return Result.ok(chatService.detail(AuthContext.get(), id));
    }

    @PostMapping("/conversations/{id}/messages")
    public Result<Map<String, Object>> send(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        String content = body.get("content") == null ? null : String.valueOf(body.get("content"));
        return Result.ok(chatService.send(AuthContext.get(), id, content));
    }

    @PostMapping("/read-all")
    public Result<Void> readAll() {
        chatService.readAll(AuthContext.get());
        return Result.ok();
    }

    /** 员工发起会话时选择顾客/店员 */
    @GetMapping("/contacts")
    public Result<Map<String, Object>> contacts() {
        return Result.ok(chatService.contacts(AuthContext.get()));
    }
}
