package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.Result;
import com.tearoom.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService authService;

    @PostMapping("/login")
    public Result<Map<String, Object>> login(@RequestBody Map<String, Object> body) {
        String account = body.get("account") == null ? null : String.valueOf(body.get("account"));
        String password = body.get("password") == null ? null : String.valueOf(body.get("password"));
        return Result.ok(authService.login(account, password));
    }

    @PostMapping("/logout")
    public Result<Void> logout(HttpServletRequest request) {
        String auth = request.getHeader("Authorization");
        authService.logout(auth != null && auth.startsWith("Bearer ") ? auth.substring(7) : auth);
        return Result.ok();
    }

    @GetMapping("/me")
    public Result<Object> me() {
        return Result.ok(AuthContext.get());
    }
}
