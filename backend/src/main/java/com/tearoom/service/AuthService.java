package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.common.PasswordUtil;
import com.tearoom.common.TokenStore;
import com.tearoom.entity.Member;
import com.tearoom.entity.Staff;
import com.tearoom.mapper.MemberMapper;
import com.tearoom.mapper.StaffMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final StaffMapper staffMapper;
    private final MemberMapper memberMapper;
    private final TokenStore tokenStore;
    private final SmsCodeService smsCodeService;
    private final LoginAttemptService loginAttemptService;
    private final OperationLogService logService;

    public Map<String, Object> login(String account, String password) {
        if (account == null || password == null || account.isBlank() || password.isBlank())
            throw new BizException("请输入账号和密码");
        account = account.trim();
        loginAttemptService.checkNotLocked(account);
        Staff staff = staffMapper.selectOne(new LambdaQueryWrapper<Staff>()
                .eq(Staff::getUsername, account).eq(Staff::getStatus, 1).last("limit 1"));
        if (staff != null) {
            if (!PasswordUtil.matches(password, staff.getPasswordHash())) throw loginAttemptService.onFailure(account);
            upgradeLegacyHash(staff, password);
            loginAttemptService.onSuccess(account);
            String token = tokenStore.issue(new LoginUser(staff.getId(), staff.getRole(), staff.getStaffName(), null, null));
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("token", token);
            res.put("role", staff.getRole());
            res.put("name", staff.getStaffName());
            res.put("userId", staff.getId());
            res.put("memberId", null);
            return res;
        }
        Member member = memberMapper.selectOne(new LambdaQueryWrapper<Member>()
                .eq(Member::getPhone, account).eq(Member::getStatus, 1).last("limit 1"));
        if (member == null || !PasswordUtil.matches(password, member.getPasswordHash())) {
            throw loginAttemptService.onFailure(account);
        }
        upgradeLegacyHash(member, password);
        loginAttemptService.onSuccess(account);
        return customerResult(member);
    }

    /** 兼容旧版 SHA-256 哈希：登录成功后透明升级为 PBKDF2 随机盐哈希 */
    private void upgradeLegacyHash(Staff staff, String rawPassword) {
        if (PasswordUtil.isLegacy(staff.getPasswordHash())) {
            staff.setPasswordHash(PasswordUtil.hash(rawPassword));
            staffMapper.updateById(staff);
        }
    }

    private void upgradeLegacyHash(Member member, String rawPassword) {
        if (PasswordUtil.isLegacy(member.getPasswordHash())) {
            member.setPasswordHash(PasswordUtil.hash(rawPassword));
            memberMapper.updateById(member);
        }
    }

    private Map<String, Object> customerResult(Member member) {
        String token = tokenStore.issue(new LoginUser(member.getId(), "CUSTOMER", member.getNickname(), member.getId(), null));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("token", token);
        res.put("role", "CUSTOMER");
        res.put("name", member.getNickname());
        res.put("userId", member.getId());
        res.put("memberId", member.getId());
        res.put("member", member);
        return res;
    }

    /** 发送注册 / 找回密码验证码（演示模式下接口同时返回 devCode） */
    public Map<String, Object> sendSmsCode(String phone, String scene) {
        String p = phone == null ? null : phone.trim();
        SmsCodeService.validatePhone(p);
        String sc = smsCodeService.normalizeScene(scene);
        Member existing = memberMapper.selectOne(new LambdaQueryWrapper<Member>()
                .eq(Member::getPhone, p).last("limit 1"));
        if (SmsCodeService.SCENE_REGISTER.equals(sc)) {
            if (existing != null) throw new BizException("该手机号已注册，请直接登录或找回密码");
        } else {
            if (existing == null || existing.getStatus() == null || existing.getStatus() != 1) {
                throw new BizException("该手机号尚未注册，请先注册");
            }
        }
        return smsCodeService.send(p, sc);
    }

    /** 会员自助注册：校验短信验证码 → 创建会员（默认普通会员 1 级、无折扣、零余额）→ 自动登录 */
    @Transactional
    public Map<String, Object> register(String phone, String code, String password, String nickname) {
        String p = phone == null ? null : phone.trim();
        SmsCodeService.validatePhone(p);
        validatePassword(password);
        String nick = nickname == null ? "" : nickname.trim();
        if (nick.isEmpty()) nick = "茶友" + p.substring(p.length() - 4);
        if (nick.length() > 30) throw new BizException("昵称不能超过 30 个字");
        Long exists = memberMapper.selectCount(new LambdaQueryWrapper<Member>().eq(Member::getPhone, p));
        if (exists != null && exists > 0) throw new BizException("该手机号已注册，请直接登录或找回密码");
        smsCodeService.verify(p, SmsCodeService.SCENE_REGISTER, code);
        Member m = new Member();
        m.setPhone(p);
        m.setPasswordHash(PasswordUtil.hash(password));
        m.setNickname(nick);
        m.setMemberLevel(1);
        m.setDiscountRate(BigDecimal.ONE);
        m.setPrincipalBalance(BigDecimal.ZERO);
        m.setGiftBalance(BigDecimal.ZERO);
        m.setNoShowCount(0);
        m.setStatus(1);
        LocalDateTime now = LocalDateTime.now();
        m.setCreatedAt(now);
        m.setUpdatedAt(now);
        try {
            memberMapper.insert(m);
        } catch (DuplicateKeyException e) {
            throw new BizException("该手机号已注册，请直接登录或找回密码");
        }
        return customerResult(m);
    }

    /** 找回密码：校验短信验证码 → 更新密码 → 注销该会员所有旧登录 token 并清除登录锁定 */
    @Transactional
    public Map<String, Object> resetPassword(String phone, String code, String newPassword) {
        String p = phone == null ? null : phone.trim();
        SmsCodeService.validatePhone(p);
        validatePassword(newPassword);
        Member m = memberMapper.selectOne(new LambdaQueryWrapper<Member>()
                .eq(Member::getPhone, p).last("limit 1"));
        if (m == null || m.getStatus() == null || m.getStatus() != 1) throw new BizException("该手机号尚未注册，请先注册");
        smsCodeService.verify(p, SmsCodeService.SCENE_RESET, code);
        m.setPasswordHash(PasswordUtil.hash(newPassword));
        m.setUpdatedAt(LocalDateTime.now());
        memberMapper.updateById(m);
        tokenStore.revokeByMemberId(m.getId());
        loginAttemptService.clear(p);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("reset", true);
        res.put("phone", p);
        res.put("message", "密码已重置，请使用新密码登录");
        return res;
    }

    /**
     * 已登录用户修改自己的密码（员工 / 会员均可）：
     * 校验原密码 → 更新为 PBKDF2 哈希 → 注销该账号全部旧会话 → 为当前设备签发新 token。
     */
    @Transactional
    public Map<String, Object> changePassword(LoginUser user, String oldPassword, String newPassword) {
        if (user == null) throw new BizException(401, "未登录或登录已失效");
        if (oldPassword == null || oldPassword.isBlank()) throw new BizException("请输入原密码");
        validatePassword(newPassword);
        if (oldPassword.equals(newPassword)) throw new BizException("新密码不能与原密码相同");
        String newToken;
        if (user.isCustomer()) {
            Member m = user.memberId() == null ? null : memberMapper.selectById(user.memberId());
            if (m == null || m.getStatus() == null || m.getStatus() != 1) throw new BizException("会员不存在或已停用");
            if (!PasswordUtil.matches(oldPassword, m.getPasswordHash())) throw new BizException("原密码不正确");
            m.setPasswordHash(PasswordUtil.hash(newPassword));
            m.setUpdatedAt(LocalDateTime.now());
            memberMapper.updateById(m);
            tokenStore.revokeByMemberId(m.getId());
            loginAttemptService.clear(m.getPhone());
            logService.log(user, "CHANGE_PASSWORD", "MEMBER", m.getId(), "会员修改登录密码");
            newToken = tokenStore.issue(new LoginUser(m.getId(), "CUSTOMER", m.getNickname(), m.getId(), null));
        } else {
            Staff s = staffMapper.selectById(user.id());
            if (s == null || s.getStatus() == null || s.getStatus() != 1) throw new BizException("员工不存在或已停用");
            if (!PasswordUtil.matches(oldPassword, s.getPasswordHash())) throw new BizException("原密码不正确");
            s.setPasswordHash(PasswordUtil.hash(newPassword));
            staffMapper.updateById(s);
            tokenStore.revokeByStaffId(s.getId());
            loginAttemptService.clear(s.getUsername());
            logService.log(user, "CHANGE_PASSWORD", "STAFF", s.getId(), "员工修改登录密码");
            newToken = tokenStore.issue(new LoginUser(s.getId(), s.getRole(), s.getStaffName(), null, null));
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("token", newToken);
        res.put("message", "密码修改成功");
        return res;
    }

    /** 店长重置其他员工登录密码：更新为 PBKDF2 → 注销该员工全部旧会话 → 清除登录失败锁定 */
    @Transactional
    public Map<String, Object> adminResetStaffPassword(LoginUser manager, Long staffId, String newPassword) {
        if (manager == null || !manager.isManager()) throw new BizException(403, "仅店长可重置员工密码");
        validatePassword(newPassword);
        Staff s = staffId == null ? null : staffMapper.selectById(staffId);
        if (s == null) throw new BizException("员工不存在");
        if (Objects.equals(s.getId(), manager.id())) {
            throw new BizException("不能在员工管理中重置自己的密码，请使用“修改密码”");
        }
        s.setPasswordHash(PasswordUtil.hash(newPassword));
        staffMapper.updateById(s);
        tokenStore.revokeByStaffId(s.getId());
        loginAttemptService.clear(s.getUsername());
        logService.log(manager, "STAFF_RESET_PASSWORD", "STAFF", s.getId(),
                "重置员工「" + s.getStaffName() + "（" + s.getUsername() + "）」的登录密码");
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("reset", true);
        res.put("message", "员工密码已重置，其旧登录状态已失效");
        return res;
    }

    public static void validatePassword(String password) {
        if (password == null || password.length() < 6 || password.length() > 20) {
            throw new BizException("密码长度需为 6~20 位");
        }
        if (!password.equals(password.trim())) throw new BizException("密码不能包含首尾空格");
    }

    public void logout(String token) {
        tokenStore.revoke(token);
    }
}
