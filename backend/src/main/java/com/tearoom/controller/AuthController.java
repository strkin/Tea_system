package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.Result;
import com.tearoom.service.AuthService;
import com.tearoom.service.WechatAuthService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {
    private final AuthService authService;
    private final WechatAuthService wechatAuthService;

    @PostMapping("/login")
    public Result<Map<String, Object>> login(@RequestBody Map<String, Object> body) {
        String account = body.get("account") == null ? null : String.valueOf(body.get("account"));
        String password = body.get("password") == null ? null : String.valueOf(body.get("password"));
        return Result.ok(authService.login(account, password));
    }

    /**
     * 微信小程序登录：body {code, phone?, password?}
     * 首次登录未绑定会员时返回 needBind=true；带手机号与密码再次调用即可绑定并登录。
     */
    @PostMapping("/wx-login")
    public Result<Map<String, Object>> wxLogin(@RequestBody Map<String, Object> body) {
        String code = body.get("code") == null ? null : String.valueOf(body.get("code"));
        String phone = body.get("phone") == null ? null : String.valueOf(body.get("phone"));
        String password = body.get("password") == null ? null : String.valueOf(body.get("password"));
        return Result.ok(wechatAuthService.wxLogin(code, phone, password));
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
