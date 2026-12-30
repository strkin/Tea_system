package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.common.PasswordUtil;
import com.tearoom.common.TokenStore;
import com.tearoom.config.WechatProperties;
import com.tearoom.entity.Member;
import com.tearoom.entity.MemberOpenid;
import com.tearoom.mapper.MemberMapper;
import com.tearoom.mapper.MemberOpenidMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 微信小程序登录：
 * - 小程序 wx.login 拿到 code 后调用 /api/auth/wx-login；
 * - 真实模式用 code 调微信 jscode2session 换取 openid；
 * - 未绑定会员时返回 needBind=true，前端再带手机号+密码调用一次完成绑定并登录；
 * - 本地未配置 AppID/AppSecret 且 mock-enabled=true 时，用稳定的设备 code 生成模拟 openid，流程与真实模式一致。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WechatAuthService {
    private final WechatProperties props;
    private final ObjectMapper objectMapper;
    private final MemberMapper memberMapper;
    private final MemberOpenidMapper openidMapper;
    private final TokenStore tokenStore;
    private final LoginAttemptService loginAttemptService;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    public Map<String, Object> wxLogin(String code, String phone, String password) {
        if (code == null || code.isBlank()) throw new BizException("缺少微信登录凭证 code");
        boolean real = props.loginConfigured();
        if (!real && !props.isMockEnabled()) {
            throw new BizException("微信小程序登录未配置，请设置 WECHAT_APP_ID / WECHAT_APP_SECRET");
        }
        String openid = real ? code2Session(code.trim()) : mockOpenid(code.trim());
        MemberOpenid bind = openidMapper.selectOne(new LambdaQueryWrapper<MemberOpenid>()
                .eq(MemberOpenid::getOpenid, openid).last("limit 1"));
        if (bind != null) {
            Member m = memberMapper.selectById(bind.getMemberId());
            if (m == null || m.getStatus() == null || m.getStatus() != 1) throw new BizException("会员不存在或已停用");
            return loginResult(m, real);
        }
        String p = trimToNull(phone);
        String pw = trimToNull(password);
        if (p == null || pw == null) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("needBind", true);
            res.put("mock", !real);
            return res;
        }
        loginAttemptService.checkNotLocked(p);
        Member m = memberMapper.selectOne(new LambdaQueryWrapper<Member>()
                .eq(Member::getPhone, p).eq(Member::getStatus, 1).last("limit 1"));
        if (m == null || !PasswordUtil.matches(pw, m.getPasswordHash())) throw loginAttemptService.onFailure(p);
        loginAttemptService.onSuccess(p);
        if (PasswordUtil.isLegacy(m.getPasswordHash())) {
            m.setPasswordHash(PasswordUtil.hash(pw));
            m.setUpdatedAt(LocalDateTime.now());
            memberMapper.updateById(m);
        }
        MemberOpenid byMember = openidMapper.selectOne(new LambdaQueryWrapper<MemberOpenid>()
                .eq(MemberOpenid::getMemberId, m.getId()).last("limit 1"));
        if (byMember != null && !byMember.getOpenid().equals(openid)) {
            throw new BizException("该会员已绑定其他微信账号");
        }
        if (byMember == null) {
            MemberOpenid b = new MemberOpenid();
            b.setMemberId(m.getId());
            b.setOpenid(openid);
            b.setCreatedAt(LocalDateTime.now());
            try {
                openidMapper.insert(b);
            } catch (DuplicateKeyException e) {
                throw new BizException("该微信已绑定其他会员或该会员已绑定其他微信");
            }
        }
        return loginResult(m, real);
    }

    private Map<String, Object> loginResult(Member member, boolean real) {
        String token = tokenStore.issue(new LoginUser(member.getId(), "CUSTOMER", member.getNickname(), member.getId(), null));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("token", token);
        res.put("role", "CUSTOMER");
        res.put("name", member.getNickname());
        res.put("userId", member.getId());
        res.put("memberId", member.getId());
        res.put("member", member);
        res.put("needBind", false);
        res.put("mock", !real);
        return res;
    }

    /** 调用微信 jscode2session 换取 openid */
    private String code2Session(String code) {
        try {
            String url = props.getApiBaseUrl() + "/sns/jscode2session?appid=" + enc(props.getAppId())
                    + "&secret=" + enc(props.getAppSecret())
                    + "&js_code=" + enc(code) + "&grant_type=authorization_code";
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10)).GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new BizException("微信登录接口错误（HTTP " + response.statusCode() + "）");
            }
            Map<String, Object> json = objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
            Object errcode = json.get("errcode");
            if (errcode != null && !"0".equals(String.valueOf(errcode))) {
                throw new BizException("微信登录失败：" + json.get("errmsg") + "（errcode=" + errcode + "）");
            }
            Object openid = json.get("openid");
            if (openid == null || String.valueOf(openid).isBlank()) throw new BizException("微信登录未返回 openid");
            return String.valueOf(openid);
        } catch (BizException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("微信登录请求被中断");
        } catch (Exception e) {
            throw new BizException("微信登录请求失败：" + e.getMessage());
        }
    }

    /** 模拟模式：由稳定设备 code 派生固定 openid，保证重复登录能识别同一微信用户 */
    private String mockOpenid(String code) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(code.getBytes(StandardCharsets.UTF_8));
            return "mock_" + HexFormat.of().formatHex(hash).substring(0, 32);
        } catch (Exception e) {
            throw new BizException("生成模拟 openid 失败");
        }
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
