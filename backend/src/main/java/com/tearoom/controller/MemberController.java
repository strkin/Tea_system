package com.tearoom.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.tearoom.common.*;
import com.tearoom.entity.Member;
import com.tearoom.entity.WalletTransaction;
import com.tearoom.mapper.MemberMapper;
import com.tearoom.service.WalletService;
import com.tearoom.service.OperationLogService;
import com.tearoom.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/members")
@RequiredArgsConstructor
public class MemberController {
    private final MemberMapper memberMapper;
    private final WalletService walletService;
    private final OperationLogService logService;
    private final PaymentService paymentService;

    private void requireStaff() {
        if (AuthContext.get().isCustomer()) throw new BizException(403, "无权访问");
    }

    @GetMapping
    public Result<List<Member>> list() {
        requireStaff();
        return Result.ok(memberMapper.selectList(new LambdaQueryWrapper<Member>().orderByDesc(Member::getId)));
    }

    @GetMapping("/me")
    public Result<Member> me() {
        LoginUser u = AuthContext.get();
        if (u.memberId() == null) throw new BizException("当前账号不是会员");
        return Result.ok(memberMapper.selectById(u.memberId()));
    }

    @GetMapping("/me/transactions")
    public Result<List<WalletTransaction>> myTxns() {
        LoginUser u = AuthContext.get();
        if (u.memberId() == null) throw new BizException("当前账号不是会员");
        return Result.ok(walletService.transactions(u.memberId()));
    }

    @GetMapping("/recharge-packages")
    public Result<List<Map<String, Object>>> rechargePackages() {
        return Result.ok(WalletService.rechargePackages());
    }

    /** 顾客自助充值：统一走支付单与模拟支付通道，生成支付记录与充值流水 */
    @PostMapping("/me/recharge")
    public Result<Member> selfRecharge(@RequestBody Map<String, Object> body) {
        LoginUser u = AuthContext.get();
        if (u.memberId() == null) throw new BizException("当前账号不是会员");
        if (!Boolean.TRUE.equals(paymentService.config().get("mock"))) {
            throw new BizException("当前支付通道不支持网页端自助充值，请使用微信小程序或到店充值");
        }
        BigDecimal amount = Params.toDec(body.get("amount"));
        Map<String, Object> order = paymentService.createOrder(u,
                Map.of("bizType", "RECHARGE", "amount", amount, "channel", "NATIVE"));
        paymentService.mockPay(u, String.valueOf(order.get("payNo")));
        Member m = memberMapper.selectById(u.memberId());
        logService.log(u, "SELF_RECHARGE", "MEMBER", u.memberId(),
                "会员自助充值本金 " + amount + "，赠送 " + WalletService.giftOf(amount));
        return Result.ok(m);
    }

    @GetMapping("/{id}/transactions")
    public Result<List<WalletTransaction>> txns(@PathVariable Long id) {
        LoginUser u = AuthContext.get();
        if (u.isCustomer() && !u.memberId().equals(id)) throw new BizException(403, "无权查看他人流水");
        return Result.ok(walletService.transactions(id));
    }

    /** 解除会员预订限制并清零爽约次数（仅店长） */
    @PostMapping("/{id}/reset-credit")
    public Result<Member> resetCredit(@PathVariable Long id) {
        LoginUser u = AuthContext.get();
        if (!u.isManager()) throw new BizException(403, "仅店长可解除预订限制");
        Member m = memberMapper.selectById(id);
        if (m == null) throw new BizException("会员不存在");
        int oldCount = m.getNoShowCount() == null ? 0 : m.getNoShowCount();
        LocalDateTime oldUntil = m.getBlacklistUntil();
        memberMapper.update(null, new LambdaUpdateWrapper<Member>()
                .eq(Member::getId, id)
                .set(Member::getNoShowCount, 0)
                .set(Member::getBlacklistUntil, null));
        logService.log(u, "RESET_CREDIT", "MEMBER", id,
                "解除会员「" + m.getNickname() + "」预订限制并清零爽约次数（原爽约 " + oldCount + " 次"
                        + (oldUntil == null ? "" : "，原限制至 " + oldUntil) + "）");
        return Result.ok(memberMapper.selectById(id));
    }

    @PostMapping("/{id}/recharge")
    public Result<Member> recharge(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        requireStaff();
        BigDecimal amount = Params.toDec(body.get("amount"));
        BigDecimal gift = Params.toDec(body.get("giftAmount"));
        Integer months = Params.toInt(body.get("giftMonths"));
        Member m = walletService.recharge(id, amount, gift, months, AuthContext.get().id());
        logService.log(AuthContext.get(), "RECHARGE", "MEMBER", id,
                "会员「" + m.getNickname() + "」充值本金 " + amount + "，赠送 " + (gift == null ? "0" : gift) + "，赠送有效期 " + (months == null ? 12 : months) + " 个月");
        return Result.ok(memberMapper.selectById(m.getId()));
    }
}
