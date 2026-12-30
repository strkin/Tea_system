package com.tearoom.common;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

@Component
@RequiredArgsConstructor
public class AuthInterceptor implements HandlerInterceptor {
    private final TokenStore tokenStore;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true;
        String path = request.getRequestURI();
        boolean publicStatus = path.equals("/api/store/status") && "GET".equalsIgnoreCase(request.getMethod());
        if (!path.startsWith("/api/") || publicStatus || path.equals("/api/auth/login") || path.equals("/api/auth/wx-login")
                || path.equals("/api/auth/register") || path.equals("/api/auth/sms/send") || path.equals("/api/auth/password/reset")
                || path.equals("/api/pay/config")) return true;
        String auth = request.getHeader("Authorization");
        String token = auth != null && auth.startsWith("Bearer ") ? auth.substring(7) : auth;
        LoginUser user = tokenStore.get(token);
        if (user == null) {
            response.setStatus(200);
            response.setContentType("application/json;charset=UTF-8");
            response.getOutputStream().write(objectMapper.writeValueAsString(Result.fail(401, "未登录或登录已失效")).getBytes(StandardCharsets.UTF_8));
            return false;
        }
        AuthContext.set(user);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        AuthContext.clear();
    }
}
