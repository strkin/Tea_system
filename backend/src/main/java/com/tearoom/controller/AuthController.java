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

    /** 发送手机验证码：body {phone, scene: REGISTER | RESET} */
    @PostMapping("/sms/send")
    public Result<Map<String, Object>> sendSms(@RequestBody Map<String, Object> body) {
        String phone = body.get("phone") == null ? null : String.valueOf(body.get("phone"));
        String scene = body.get("scene") == null ? null : String.valueOf(body.get("scene"));
        return Result.ok(authService.sendSmsCode(phone, scene));
    }

    /** 会员自助注册：body {phone, code, password, nickname?}，成功后自动登录（返回 token 与会员信息） */
    @PostMapping("/register")
    public Result<Map<String, Object>> register(@RequestBody Map<String, Object> body) {
        String phone = body.get("phone") == null ? null : String.valueOf(body.get("phone"));
        String code = body.get("code") == null ? null : String.valueOf(body.get("code"));
        String password = body.get("password") == null ? null : String.valueOf(body.get("password"));
        String nickname = body.get("nickname") == null ? null : String.valueOf(body.get("nickname"));
        return Result.ok(authService.register(phone, code, password, nickname));
    }

    /** 找回密码：body {phone, code, newPassword}，重置后注销该会员旧登录态 */
    @PostMapping("/password/reset")
    public Result<Map<String, Object>> resetPassword(@RequestBody Map<String, Object> body) {
        String phone = body.get("phone") == null ? null : String.valueOf(body.get("phone"));
        String code = body.get("code") == null ? null : String.valueOf(body.get("code"));
        String newPassword = body.get("newPassword") == null ? null : String.valueOf(body.get("newPassword"));
        return Result.ok(authService.resetPassword(phone, code, newPassword));
    }

    /** 已登录用户修改密码：body {oldPassword, newPassword}，成功后返回新 token（其他旧会话全部失效） */
    @PostMapping("/change-password")
    public Result<Map<String, Object>> changePassword(@RequestBody Map<String, Object> body) {
        String oldPassword = body.get("oldPassword") == null ? null : String.valueOf(body.get("oldPassword"));
        String newPassword = body.get("newPassword") == null ? null : String.valueOf(body.get("newPassword"));
        return Result.ok(authService.changePassword(AuthContext.get(), oldPassword, newPassword));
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
