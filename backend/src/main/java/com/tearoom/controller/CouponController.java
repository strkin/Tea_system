package com.tearoom.controller;

import com.tearoom.common.AuthContext;
import com.tearoom.common.BizException;
import com.tearoom.common.Params;
import com.tearoom.common.Result;
import com.tearoom.entity.Coupon;
import com.tearoom.service.CouponService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/coupons")
@RequiredArgsConstructor
public class CouponController {
    private final CouponService couponService;

    @GetMapping("/me")
    public Result<List<Coupon>> mine() {
        return Result.ok(couponService.mine(AuthContext.get()));
    }

    @GetMapping
    public Result<List<Coupon>> byMember(@RequestParam Long memberId) {
        if (AuthContext.get().isCustomer()) throw new BizException(403, "无权查看他人优惠券");
        return Result.ok(couponService.listByMember(memberId));
    }

    @PostMapping
    public Result<Coupon> issue(@RequestBody Map<String, Object> body) {
        if (AuthContext.get().isCustomer()) throw new BizException(403, "仅员工可发放优惠券");
        Long memberId = Params.toLong(body.get("memberId"));
        String name = body.get("couponName") == null ? null : String.valueOf(body.get("couponName"));
        Integer type = Params.toInt(body.get("discountType"));
        BigDecimal face = Params.toDec(body.get("faceValue"));
        BigDecimal min = Params.toDec(body.get("minAmount"));
        Integer days = Params.toInt(body.get("validDays"));
        return Result.ok(couponService.issue(AuthContext.get(), memberId, name, type, face, min, days));
    }
}
