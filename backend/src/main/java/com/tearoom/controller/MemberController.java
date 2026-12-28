package com.tearoom.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.*;
import com.tearoom.entity.Member;
import com.tearoom.entity.WalletTransaction;
import com.tearoom.mapper.MemberMapper;
import com.tearoom.service.WalletService;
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
        return Result.ok(memberMapper.selectById(m.getId()));
    }
}
