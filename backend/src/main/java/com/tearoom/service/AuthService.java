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
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final StaffMapper staffMapper;
    private final MemberMapper memberMapper;
    private final TokenStore tokenStore;

    public Map<String, Object> login(String account, String password) {
        if (account == null || password == null || account.isBlank() || password.isBlank())
            throw new BizException("请输入账号和密码");
        account = account.trim();
        Staff staff = staffMapper.selectOne(new LambdaQueryWrapper<Staff>()
                .eq(Staff::getUsername, account).eq(Staff::getStatus, 1).last("limit 1"));
        if (staff != null) {
            if (!PasswordUtil.matches(password, staff.getPasswordHash())) throw new BizException("账号或密码错误");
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
        if (member == null) throw new BizException("账号不存在，请检查员工账号或会员手机号");
        if (!PasswordUtil.matches(password, member.getPasswordHash())) throw new BizException("账号或密码错误");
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

    public void logout(String token) { tokenStore.revoke(token); }
}
