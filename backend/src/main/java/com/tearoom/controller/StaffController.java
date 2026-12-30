package com.tearoom.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.AuthContext;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.common.Params;
import com.tearoom.common.PasswordUtil;
import com.tearoom.common.Result;
import com.tearoom.entity.Staff;
import com.tearoom.mapper.StaffMapper;
import com.tearoom.service.OperationLogService;
import com.tearoom.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 员工管理（仅店长）：员工列表、新增员工（店长 / 店员 / 客服）、启用 / 停用 */
@RestController
@RequestMapping("/api/staff")
@RequiredArgsConstructor
public class StaffController {
    private final StaffMapper staffMapper;
    private final OperationLogService logService;
    private final AuthService authService;

    public static final String ROLE_MANAGER = "STORE_MANAGER";
    public static final String ROLE_CLERK = "CLERK";
    public static final String ROLE_SERVICE = "CUSTOMER_SERVICE";
    private static final Set<String> ROLES = Set.of(ROLE_MANAGER, ROLE_CLERK, ROLE_SERVICE);

    private void requireManager() {
        if (!AuthContext.get().isManager()) throw new BizException(403, "仅店长可管理员工");
    }

    @GetMapping
    public Result<List<Staff>> list() {
        requireManager();
        return Result.ok(staffMapper.selectList(new LambdaQueryWrapper<Staff>().orderByAsc(Staff::getId)));
    }

    @PostMapping
    public Result<Staff> create(@RequestBody Map<String, Object> body) {
        LoginUser user = AuthContext.get();
        requireManager();
        String username = str(body.get("username"));
        String staffName = str(body.get("staffName"));
        String phone = str(body.get("phone"));
        String role = str(body.get("role")).toUpperCase();
        String password = str(body.get("password"));
        if (username == null || !username.matches("[A-Za-z0-9_]{3,30}")) throw new BizException("账号需为 3~30 位字母、数字或下划线");
        if (staffName == null || staffName.length() > 30) throw new BizException("请填写员工姓名（不超过 30 字）");
        if (phone != null && phone.length() > 20) throw new BizException("手机号格式不正确");
        if (!ROLES.contains(role)) throw new BizException("请选择员工类别（店长 / 店员 / 客服）");
        if (ROLE_SERVICE.equals(role) && phone == null) throw new BizException("请填写客服联系电话");
        if (password == null) password = "123456";
        if (password.length() < 6 || password.length() > 20) throw new BizException("密码长度需为 6~20 位");

        Long exists = staffMapper.selectCount(new LambdaQueryWrapper<Staff>().eq(Staff::getUsername, username));
        if (exists != null && exists > 0) throw new BizException("登录账号已存在");

        Staff s = new Staff();
        s.setUsername(username);
        s.setPasswordHash(PasswordUtil.hash(password));
        s.setStaffName(staffName);
        s.setRole(role);
        s.setPhone(phone);
        s.setStatus(1);
        s.setCreatedAt(LocalDateTime.now());
        staffMapper.insert(s);
        logService.log(user, "STAFF_CREATE", "STAFF", s.getId(), "新增" + roleName(role) + "：" + staffName + "（" + username + "）");
        return Result.ok(s);
    }

    @PutMapping("/{id}/status")
    public Result<Staff> updateStatus(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        LoginUser user = AuthContext.get();
        requireManager();
        Staff s = staffMapper.selectById(id);
        if (s == null) throw new BizException("员工不存在");
        if (s.getId().equals(user.id())) throw new BizException("不能停用自己的账号");
        Integer status = Params.toInt(body.get("status"));
        if (status == null || (status != 0 && status != 1)) throw new BizException("状态不正确");
        s.setStatus(status);
        staffMapper.updateById(s);
        logService.log(user, "STAFF_STATUS", "STAFF", s.getId(), (status == 1 ? "启用" : "停用") + roleName(s.getRole()) + "：" + s.getStaffName());
        return Result.ok(s);
    }

    /** 店长重置其他员工登录密码：该员工全部旧会话立即失效 */
    @PutMapping("/{id}/password")
    public Result<Map<String, Object>> resetPassword(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        LoginUser user = AuthContext.get();
        requireManager();
        String password = body == null || body.get("password") == null ? null : String.valueOf(body.get("password"));
        return Result.ok(authService.adminResetStaffPassword(user, id, password));
    }

    private String str(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }

    private String roleName(String role) {
        if (ROLE_MANAGER.equals(role)) return "店长";
        if (ROLE_CLERK.equals(role)) return "店员";
        if (ROLE_SERVICE.equals(role)) return "客服";
        return role;
    }
}
