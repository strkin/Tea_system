package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.Result;
import com.tearoom.service.ChatCallService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 语音通话：呼叫、接听、拒绝、挂断、WebRTC 信令中转（/api/chat/calls） */
@RestController
@RequestMapping("/api/chat/calls")
@RequiredArgsConstructor
public class ChatCallController {
    private final ChatCallService callService;

    @PostMapping
    public Result<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        Long conversationId = body.get("conversationId") == null ? null : Long.valueOf(String.valueOf(body.get("conversationId")));
        return Result.ok(callService.create(AuthContext.get(), conversationId));
    }

    @GetMapping("/incoming")
    public Result<List<Map<String, Object>>> incoming() {
        return Result.ok(callService.incoming(AuthContext.get()));
    }

    @GetMapping("/{id}")
    public Result<Map<String, Object>> detail(@PathVariable Long id) {
        return Result.ok(callService.detail(AuthContext.get(), id));
    }

    @PostMapping("/{id}/accept")
    public Result<Map<String, Object>> accept(@PathVariable Long id) {
        return Result.ok(callService.accept(AuthContext.get(), id));
    }

    @PostMapping("/{id}/reject")
    public Result<Map<String, Object>> reject(@PathVariable Long id) {
        return Result.ok(callService.end(AuthContext.get(), id));
    }

    @PostMapping("/{id}/end")
    public Result<Map<String, Object>> end(@PathVariable Long id) {
        return Result.ok(callService.end(AuthContext.get(), id));
    }

    @GetMapping("/{id}/signals")
    public Result<List<Map<String, Object>>> signals(@PathVariable Long id, @RequestParam(required = false) Long afterId) {
        return Result.ok(callService.signals(AuthContext.get(), id, afterId));
    }

    @PostMapping("/{id}/signals")
    public Result<Map<String, Object>> signal(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        String payload = body.get("payload") == null ? null : String.valueOf(body.get("payload"));
        return Result.ok(callService.signal(AuthContext.get(), id, payload));
    }
}
