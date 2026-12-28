package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.BizException;
import com.tearoom.entity.Member;
import com.tearoom.entity.WalletTransaction;
import com.tearoom.mapper.MemberMapper;
import com.tearoom.mapper.WalletTransactionMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

@Service
@RequiredArgsConstructor
public class WalletService {
    private final MemberMapper memberMapper;
    private final WalletTransactionMapper txnMapper;
    private final NotificationService notificationService;

    public static final BigDecimal ZERO = new BigDecimal("0.00");

    @Data
    public static class DeductResult {
        private BigDecimal principalUsed;
        private BigDecimal giftUsed;
        private BigDecimal total;
    }

    public Member requireMember(Long memberId) {
        Member m = memberMapper.selectById(memberId);
        if (m == null) throw new BizException("会员不存在");
        return m;
    }

    public List<WalletTransaction> transactions(Long memberId) {
        List<WalletTransaction> list = txnMapper.selectList(new LambdaQueryWrapper<WalletTransaction>()
                .eq(WalletTransaction::getMemberId, memberId).orderByDesc(WalletTransaction::getId));
        Member m = memberMapper.selectById(memberId);
        if (m != null) list.forEach(t -> t.setMemberName(m.getNickname()));
        return list;
    }

    @Transactional
    public Member recharge(Long memberId, BigDecimal amount, BigDecimal gift, Integer giftMonths, Long operatorId) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) throw new BizException("充值金额必须大于 0");
        amount = amount.setScale(2, RoundingMode.HALF_UP);
        gift = gift == null ? ZERO : gift.max(ZERO).setScale(2, RoundingMode.HALF_UP);
        Member m = requireMember(memberId);
        BigDecimal newPrincipal = nz(m.getPrincipalBalance()).add(amount);
        BigDecimal newGift = nz(m.getGiftBalance()).add(gift);
        int months = giftMonths == null || giftMonths <= 0 ? 12 : giftMonths;
        m.setPrincipalBalance(newPrincipal);
        m.setGiftBalance(newGift);
        if (gift.compareTo(ZERO) > 0) {
            m.setGiftExpireAt(LocalDateTime.now().plusMonths(months));
        }
        memberMapper.updateById(m);
        saveTxn(m, 1, amount, gift, null, null, operatorId, "储值充值" + (gift.compareTo(ZERO) > 0 ? "，赠送 " + gift : ""));
        notificationService.notifyMember(memberId, "RECHARGE", "充值到账",
                "您的账户已充值 ￥" + amount + (gift.compareTo(ZERO) > 0 ? "，赠送 ￥" + gift + "（有效期 " + months + " 个月）" : "")
                        + "，当前本金余额 ￥" + newPrincipal + "，赠送余额 ￥" + newGift + "。", null, "WALLET", memberId);
        return m;
    }

    /** 充值赠送规则：固定档位才有赠送，由服务端判定，不信任前端传入 */
    public static BigDecimal giftOf(BigDecimal amount) {
        if (amount == null) return ZERO;
        BigDecimal a = amount.setScale(2, RoundingMode.HALF_UP);
        if (a.compareTo(new BigDecimal("200")) == 0) return new BigDecimal("20.00");
        if (a.compareTo(new BigDecimal("500")) == 0) return new BigDecimal("50.00");
        if (a.compareTo(new BigDecimal("1000")) == 0) return new BigDecimal("120.00");
        if (a.compareTo(new BigDecimal("2000")) == 0) return new BigDecimal("300.00");
        return ZERO;
    }

    public static List<Map<String, Object>> rechargePackages() {
        String[][] defs = {{"200", "20.00", ""}, {"500", "50.00", "热门"}, {"1000", "120.00", "超值"}, {"2000", "300.00", "尊享"}};
        List<Map<String, Object>> list = new ArrayList<>();
        for (String[] d : defs) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("amount", new BigDecimal(d[0]).setScale(2, RoundingMode.HALF_UP));
            m.put("gift", new BigDecimal(d[1]));
            m.put("tag", d[2]);
            list.add(m);
        }
        return list;
    }

    /** 顾客自助充值：金额由顾客输入，赠送金额由服务端按档位规则计算 */
    @Transactional
    public Member selfRecharge(Long memberId, BigDecimal amount) {
        if (memberId == null) throw new BizException("当前账号不是会员");
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) throw new BizException("请输入大于 0 的充值金额");
        if (amount.stripTrailingZeros().scale() > 2) throw new BizException("充值金额最多保留两位小数");
        amount = amount.setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(new BigDecimal("1")) < 0) throw new BizException("单笔充值金额不能低于 1 元");
        if (amount.compareTo(new BigDecimal("20000")) > 0) throw new BizException("单笔充值金额不能超过 20000 元");
        BigDecimal gift = giftOf(amount);
        return recharge(memberId, amount, gift, 12, null);
    }

    /**
     * 消费扣款：先扣赠送金额（未过期），再扣本金；余额不足抛出业务异常。
     */
    @Transactional
    public DeductResult deduct(Long memberId, BigDecimal amount, Long billId, Long bookingId, Long operatorId, String remark) {
        amount = nz(amount).setScale(2, RoundingMode.HALF_UP);
        Member m = requireMember(memberId);
        BigDecimal availableGift = nz(m.getGiftBalance());
        if (m.getGiftExpireAt() != null && m.getGiftExpireAt().isBefore(LocalDateTime.now())) {
            availableGift = ZERO;
        }
        BigDecimal giftUse = availableGift.min(amount);
        BigDecimal remain = amount.subtract(giftUse);
        BigDecimal principal = nz(m.getPrincipalBalance());
        if (principal.compareTo(remain) < 0) {
            notificationService.notifyMember(memberId, "BALANCE_LOW", "储值余额不足",
                    "您当前储值余额不足以支付本次 ￥" + amount + " 的费用（本金 " + principal + "，可用赠送 " + availableGift + "），请先充值或选择在线支付。", null, "WALLET", memberId);
            throw new BizException("储值余额不足（本金 " + principal + "，可用赠送 " + availableGift + "），请先充值或选择在线支付");
        }
        BigDecimal newPrincipal = principal.subtract(remain);
        BigDecimal newGift = nz(m.getGiftBalance()).subtract(giftUse);
        m.setPrincipalBalance(newPrincipal);
        m.setGiftBalance(newGift);
        memberMapper.updateById(m);
        saveTxn(m, 3, remain, giftUse, billId, bookingId, operatorId, remark == null ? "消费扣款" : remark);
        DeductResult r = new DeductResult();
        r.setPrincipalUsed(remain);
        r.setGiftUsed(giftUse);
        r.setTotal(amount);
        return r;
    }

    @Transactional
    public void refund(Long memberId, BigDecimal amount, Long bookingId, String remark) {
        amount = nz(amount).setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(BigDecimal.ZERO) <= 0) return;
        Member m = requireMember(memberId);
        m.setPrincipalBalance(nz(m.getPrincipalBalance()).add(amount));
        memberMapper.updateById(m);
        saveTxn(m, 4, amount, ZERO, null, bookingId, null, remark == null ? "退款" : remark);
    }

    private void saveTxn(Member m, int type, BigDecimal amount, BigDecimal gift, Long billId, Long bookingId, Long operatorId, String remark) {
        WalletTransaction t = new WalletTransaction();
        t.setTxnNo("W" + System.currentTimeMillis() + ThreadLocalRandom.current().nextInt(100, 999));
        t.setMemberId(m.getId());
        t.setTxnType(type);
        t.setAmount(amount == null ? ZERO : amount);
        t.setGiftAmount(gift == null ? ZERO : gift);
        t.setPrincipalAfter(nz(m.getPrincipalBalance()));
        t.setGiftAfter(nz(m.getGiftBalance()));
        t.setBillId(billId);
        t.setBookingId(bookingId);
        t.setOperatorId(operatorId);
        t.setRemark(remark);
        t.setCreatedAt(LocalDateTime.now());
        txnMapper.insert(t);
    }

    private static BigDecimal nz(BigDecimal v) { return v == null ? ZERO : v; }
}
