package com.tearoom.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.*;
import com.tearoom.entity.Member;
import com.tearoom.entity.WalletTransaction;
import com.tearoom.mapper.MemberMapper;
import com.tearoom.service.WalletService;
import com.tearoom.service.OperationLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/members")
@RequiredArgsConstructor
public class MemberController {
    private final MemberMapper memberMapper;
    private final WalletService walletService;
    private final OperationLogService logService;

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

    /** 顾客自助充值（演示环境为模拟在线支付） */
    @PostMapping("/me/recharge")
    public Result<Member> selfRecharge(@RequestBody Map<String, Object> body) {
        LoginUser u = AuthContext.get();
        if (u.memberId() == null) throw new BizException("当前账号不是会员");
        BigDecimal amount = Params.toDec(body.get("amount"));
        Member m = walletService.selfRecharge(u.memberId(), amount);
        logService.log(u, "SELF_RECHARGE", "MEMBER", u.memberId(),
                "会员自助充值本金 " + amount + "，赠送 " + WalletService.giftOf(amount));
        return Result.ok(memberMapper.selectById(m.getId()));
    }

    @GetMapping("/{id}/transactions")
    public Result<List<WalletTransaction>> txns(@PathVariable Long id) {
        LoginUser u = AuthContext.get();
        if (u.isCustomer() && !u.memberId().equals(id)) throw new BizException(403, "无权查看他人流水");
        return Result.ok(walletService.transactions(id));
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
