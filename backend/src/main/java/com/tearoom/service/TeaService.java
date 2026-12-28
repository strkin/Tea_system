package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.Dates;
import com.tearoom.common.LoginUser;
import com.tearoom.entity.Member;
import com.tearoom.entity.Staff;
import com.tearoom.entity.TeaStorage;
import com.tearoom.entity.TeaUsage;
import com.tearoom.mapper.MemberMapper;
import com.tearoom.mapper.StaffMapper;
import com.tearoom.mapper.TeaStorageMapper;
import com.tearoom.mapper.TeaUsageMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TeaService {
    private final TeaStorageMapper storageMapper;
    private final TeaUsageMapper usageMapper;
    private final MemberMapper memberMapper;
    private final StaffMapper staffMapper;
    private final OperationLogService logService;
    private final NotificationService notificationService;
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    public List<TeaStorage> list(LoginUser user) {
        LambdaQueryWrapper<TeaStorage> w = new LambdaQueryWrapper<>();
        if (user.isCustomer()) w.eq(TeaStorage::getMemberId, user.memberId());
        w.orderByDesc(TeaStorage::getId);
        List<TeaStorage> list = storageMapper.selectList(w);
        Map<Long, Member> members = memberMapper.selectList(null).stream().collect(Collectors.toMap(Member::getId, m -> m));
        LocalDate today = LocalDate.now();
        for (TeaStorage s : list) {
            Member m = members.get(s.getMemberId());
            s.setMemberName(m == null ? null : m.getNickname());
            long days = ChronoUnit.DAYS.between(today, s.getExpireDate());
            s.setDaysLeft(days);
            s.setNearExpire(s.getStatus() != null && s.getStatus() == 1 && days <= 30);
        }
        return list;
    }

    @Transactional
    public TeaStorage add(Map<String, Object> body, LoginUser user) {
        boolean customer = user.isCustomer();
        Long memberId = customer ? user.memberId() : toLong(body.get("memberId"));
        if (memberId == null) throw new BizException("请选择寄存顾客");
        if (memberMapper.selectById(memberId) == null) throw new BizException("会员不存在");
        String teaName = str(body.get("teaName"));
        String category = str(body.get("category"));
        if (teaName == null || teaName.isBlank()) throw new BizException("请填写茶叶名称");
        teaName = teaName.trim();
        if (teaName.length() > 30) throw new BizException("茶叶名称不能超过 30 个字");
        if (category == null || category.isBlank()) throw new BizException("请填写茶叶品类");
        category = category.trim();
        if (category.length() > 20) throw new BizException("茶叶品类不能超过 20 个字");
        BigDecimal total = dec(body.get("totalGrams"));
        if (total == null || total.compareTo(BigDecimal.ZERO) <= 0) throw new BizException("入库重量必须大于 0");
        if (total.compareTo(new BigDecimal("50000")) > 0) throw new BizException("单次寄存重量不能超过 50000 克");
        LocalDate storageDate = Dates.parseDate(str(body.get("storageDate")));
        if (storageDate == null) storageDate = LocalDate.now();
        if (storageDate.isAfter(LocalDate.now())) throw new BizException("寄存日期不能晚于今天");
        int shelf = 180;
        if (body.get("shelfLifeDays") != null && !String.valueOf(body.get("shelfLifeDays")).isBlank()) {
            try {
                shelf = Integer.parseInt(String.valueOf(body.get("shelfLifeDays")).trim());
            } catch (NumberFormatException e) {
                throw new BizException("保质期天数不正确");
            }
        }
        if (shelf <= 0 || shelf > 3650) throw new BizException("保质期天数需在 1 至 3650 天之间");
        String canNo = customer ? null : str(body.get("canNo"));
        if (canNo == null || canNo.isBlank()) canNo = generateCanNo();

        TeaStorage s = new TeaStorage();
        s.setMemberId(memberId);
        s.setCanNo(canNo.trim());
        s.setTeaName(teaName);
        s.setCategory(category);
        s.setTotalGrams(total.setScale(2, RoundingMode.HALF_UP));
        s.setRemainingGrams(total.setScale(2, RoundingMode.HALF_UP));
        s.setStorageDate(storageDate);
        s.setShelfLifeDays(shelf);
        s.setExpireDate(storageDate.plusDays(shelf));
        s.setStatus(1);
        String remark = str(body.get("remark"));
        if (remark != null && remark.length() > 100) remark = remark.substring(0, 100);
        s.setRemark(remark);
        s.setCreatedAt(LocalDateTime.now());
        s.setUpdatedAt(LocalDateTime.now());
        storageMapper.insert(s);
        logService.log(user, "TEA_STORE", "TEA_STORAGE", s.getId(),
                "存茶「" + s.getTeaName() + "」罐号 " + s.getCanNo() + " 入库 " + s.getTotalGrams() + " 克，到期 " + s.getExpireDate()
                        + (customer ? "（顾客自助寄存）" : "（门店登记寄存）"));
        notificationService.notifyMember(memberId, "TEA_STORE", "存茶登记成功",
                "您已寄存「" + s.getTeaName() + "」（" + s.getCategory() + "）" + s.getTotalGrams().stripTrailingZeros().toPlainString()
                        + " 克，罐号 " + s.getCanNo() + "，寄存日期 " + s.getStorageDate() + "，到期日期 " + s.getExpireDate()
                        + "。到期前 30 天会提醒您取用或续存。", null, "TEA", s.getId());
        return storageMapper.selectById(s.getId());
    }

    private String generateCanNo() {
        long n = storageMapper.selectCount(null) + 1;
        String candidate;
        while (true) {
            candidate = String.format("C%03d", n);
            Long c = storageMapper.selectCount(new LambdaQueryWrapper<TeaStorage>().eq(TeaStorage::getCanNo, candidate));
            if (c == 0) return candidate;
            n++;
        }
    }

    @Transactional
    public TeaStorage consume(Long storageId, BigDecimal grams, Long sessionId, LoginUser user, String remark) {
        if (grams == null || grams.compareTo(BigDecimal.ZERO) <= 0) throw new BizException("取用克数必须大于 0");
        grams = grams.setScale(2, RoundingMode.HALF_UP);
        TeaStorage s = storageMapper.selectById(storageId);
        if (s == null) throw new BizException("寄存记录不存在");
        if (s.getStatus() == null || s.getStatus() != 1) throw new BizException("该寄存记录已不在存，无法取用");
        if (s.getRemainingGrams().compareTo(grams) < 0) throw new BizException("剩余量不足，当前仅剩 " + s.getRemainingGrams() + " 克");
        s.setRemainingGrams(s.getRemainingGrams().subtract(grams));
        s.setUpdatedAt(LocalDateTime.now());
        storageMapper.updateById(s);
        TeaUsage u = new TeaUsage();
        u.setStorageId(storageId);
        u.setMemberId(s.getMemberId());
        u.setGrams(grams);
        u.setUsedAt(LocalDateTime.now());
        u.setOperatorId(user == null || user.isCustomer() ? null : user.id());
        u.setSessionId(sessionId);
        u.setRemark(remark);
        u.setCreatedAt(LocalDateTime.now());
        usageMapper.insert(u);
        return storageMapper.selectById(storageId);
    }

    public List<TeaUsage> usages(Long storageId, LoginUser user) {
        TeaStorage s = storageMapper.selectById(storageId);
        if (s == null) throw new BizException("寄存记录不存在");
        if (user.isCustomer() && !Objects.equals(s.getMemberId(), user.memberId())) throw new BizException("无权查看他人存茶记录");
        List<TeaUsage> list = usageMapper.selectList(new LambdaQueryWrapper<TeaUsage>()
                .eq(TeaUsage::getStorageId, storageId).orderByDesc(TeaUsage::getId));
        Map<Long, Staff> staff = staffMapper.selectList(null).stream().collect(Collectors.toMap(Staff::getId, x -> x));
        for (TeaUsage u : list) {
            Staff st = u.getOperatorId() == null ? null : staff.get(u.getOperatorId());
            u.setOperatorName(st == null ? "系统" : st.getStaffName());
            u.setTeaName(s.getTeaName());
            u.setCanNo(s.getCanNo());
        }
        return list;
    }

    private TeaStorage requireStorage(Long id) {
        TeaStorage s = storageMapper.selectById(id);
        if (s == null) throw new BizException("寄存记录不存在");
        return s;
    }

    private void insertUsage(TeaStorage s, BigDecimal grams, Long sessionId, LoginUser user, String remark) {
        TeaUsage u = new TeaUsage();
        u.setStorageId(s.getId());
        u.setMemberId(s.getMemberId());
        u.setGrams(grams);
        u.setUsedAt(LocalDateTime.now());
        u.setOperatorId(user == null || user.isCustomer() ? null : user.id());
        u.setSessionId(sessionId);
        u.setRemark(remark);
        u.setCreatedAt(LocalDateTime.now());
        usageMapper.insert(u);
    }

    @Transactional
    public TeaStorage renew(Long id, Integer days, LoginUser user) {
        TeaStorage s = requireStorage(id);
        if (s.getStatus() != null && (s.getStatus() == 3 || s.getStatus() == 4)) throw new BizException("已取回或已报损的存茶记录不可续存");
        int add = days == null ? 0 : days;
        if (add <= 0 || add > 3650) throw new BizException("续存天数需在 1 至 3650 天之间");
        LocalDate base = s.getExpireDate().isBefore(LocalDate.now()) ? LocalDate.now() : s.getExpireDate();
        LocalDate oldExpire = s.getExpireDate();
        s.setExpireDate(base.plusDays(add));
        s.setStatus(1);
        s.setUpdatedAt(LocalDateTime.now());
        storageMapper.updateById(s);
        logService.log(user, "TEA_RENEW", "TEA_STORAGE", s.getId(), "存茶「" + s.getTeaName() + "」罐号 " + s.getCanNo() + " 续存 " + add + " 天：" + oldExpire + " → " + s.getExpireDate());
        return storageMapper.selectById(id);
    }

    @Transactional
    public TeaStorage takeBack(Long id, LoginUser user) {
        TeaStorage s = requireStorage(id);
        if (s.getStatus() == null || s.getStatus() != 1) throw new BizException("当前存茶状态不可取回");
        BigDecimal rem = s.getRemainingGrams() == null ? ZERO : s.getRemainingGrams();
        if (rem.compareTo(ZERO) > 0) {
            insertUsage(s, rem, null, user, "取回剩余茶叶");
            s.setRemainingGrams(ZERO);
        }
        s.setStatus(3);
        s.setUpdatedAt(LocalDateTime.now());
        storageMapper.updateById(s);
        logService.log(user, "TEA_TAKE_BACK", "TEA_STORAGE", s.getId(), "存茶「" + s.getTeaName() + "」罐号 " + s.getCanNo() + " 取回，取回剩余 " + rem + " 克");
        return storageMapper.selectById(id);
    }

    @Transactional
    public TeaStorage loss(Long id, BigDecimal grams, String remark, LoginUser user) {
        TeaStorage s = requireStorage(id);
        if (s.getStatus() == null || s.getStatus() != 1) throw new BizException("当前存茶状态不可报损");
        BigDecimal rem = s.getRemainingGrams() == null ? ZERO : s.getRemainingGrams();
        if (rem.compareTo(ZERO) <= 0) throw new BizException("剩余量为 0，无需报损");
        BigDecimal g = grams == null ? rem : grams.setScale(2, RoundingMode.HALF_UP);
        if (g.compareTo(ZERO) <= 0) throw new BizException("报损克数必须大于 0");
        if (g.compareTo(rem) > 0) throw new BizException("报损克数不能超过当前剩余量 " + rem + " 克");
        BigDecimal left = rem.subtract(g);
        s.setRemainingGrams(left);
        if (left.compareTo(ZERO) == 0) s.setStatus(4);
        s.setUpdatedAt(LocalDateTime.now());
        storageMapper.updateById(s);
        insertUsage(s, g, null, user, "报损：" + (remark == null || remark.isBlank() ? "未填写原因" : remark));
        logService.log(user, "TEA_LOSS", "TEA_STORAGE", s.getId(), "存茶「" + s.getTeaName() + "」罐号 " + s.getCanNo() + " 报损 " + g + " 克，剩余 " + left + " 克" + (remark == null || remark.isBlank() ? "" : "（" + remark + "）"));
        return storageMapper.selectById(id);
    }

    @Transactional
    public TeaStorage inventory(Long id, BigDecimal actualGrams, String remark, LoginUser user) {
        TeaStorage s = requireStorage(id);
        if (s.getStatus() == null || s.getStatus() != 1) throw new BizException("仅在存状态的存茶记录可盘点");
        if (actualGrams == null || actualGrams.compareTo(ZERO) < 0) throw new BizException("请填写正确的实盘克数");
        BigDecimal rem = s.getRemainingGrams() == null ? ZERO : s.getRemainingGrams();
        BigDecimal actual = actualGrams.setScale(2, RoundingMode.HALF_UP);
        BigDecimal diff = rem.subtract(actual); // 正数表示盘亏（按消耗处理），负数表示盘盈
        if (diff.compareTo(ZERO) != 0) {
            s.setRemainingGrams(actual);
            s.setUpdatedAt(LocalDateTime.now());
            storageMapper.updateById(s);
            insertUsage(s, diff, null, user, "盘点调整：账面 " + rem + " 克，实盘 " + actual + " 克" + (remark == null || remark.isBlank() ? "" : "；" + remark));
        }
        logService.log(user, "TEA_INVENTORY", "TEA_STORAGE", s.getId(), "存茶「" + s.getTeaName() + "」罐号 " + s.getCanNo() + " 盘点：账面 " + rem + " 克，实盘 " + actual + " 克，差异 " + diff + " 克");
        return storageMapper.selectById(id);
    }

    public List<TeaStorage> reminders(LoginUser user) {
        return list(user).stream().filter(s -> Boolean.TRUE.equals(s.getNearExpire())).collect(Collectors.toList());
    }

    private static String str(Object o) { return o == null ? null : String.valueOf(o); }
    private static Long toLong(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        if (o instanceof Number n) return n.longValue();
        return Long.parseLong(String.valueOf(o));
    }
    private static BigDecimal dec(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        return new BigDecimal(String.valueOf(o));
    }
}
