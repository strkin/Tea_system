package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.entity.Coupon;
import com.tearoom.entity.Member;
import com.tearoom.mapper.CouponMapper;
import com.tearoom.mapper.MemberMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CouponService {
    private final CouponMapper couponMapper;
    private final MemberMapper memberMapper;
    private final OperationLogService logService;
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    @Data
    public static class CouponCalc {
        private Coupon coupon;
        private BigDecimal discount = ZERO;
    }

    public Coupon issue(LoginUser operator, Long memberId, String name, Integer discountType, BigDecimal faceValue,
                        BigDecimal minAmount, Integer validDays) {
        if (memberId == null || memberMapper.selectById(memberId) == null) throw new BizException("请选择会员");
        if (name == null || name.isBlank()) name = "优惠券";
        if (discountType == null || (discountType != 1 && discountType != 2)) throw new BizException("优惠类型不正确");
        if (faceValue == null || faceValue.compareTo(ZERO) <= 0) throw new BizException("请填写正确的优惠面额/折扣");
        if (discountType == 2 && faceValue.compareTo(BigDecimal.ONE) >= 0) throw new BizException("折扣券的折扣值需介于 0 与 1 之间，例如 0.90 表示九折");
        BigDecimal threshold = minAmount == null ? ZERO : minAmount.max(ZERO).setScale(2, RoundingMode.HALF_UP);
        int days = validDays == null || validDays <= 0 ? 30 : validDays;
        LocalDateTime now = LocalDateTime.now();
        Coupon c = new Coupon();
        c.setCouponCode("CP" + System.currentTimeMillis() + ThreadLocalRandom.current().nextInt(100, 999));
        c.setMemberId(memberId);
        c.setCouponName(name.trim());
        c.setDiscountType(discountType);
        c.setFaceValue(faceValue.setScale(2, RoundingMode.HALF_UP));
        c.setMinAmount(threshold);
        c.setStatus(0);
        c.setValidFrom(now);
        c.setValidTo(now.plusDays(days));
        c.setCreatedAt(now);
        couponMapper.insert(c);
        logService.log(operator, "ISSUE_COUPON", "COUPON", c.getId(),
                "向会员 " + memberId + " 发放优惠券「" + c.getCouponName() + "」，类型 " + discountType + "，面额/折扣 " + c.getFaceValue() + "，门槛 " + threshold + "，有效期 " + days + " 天");
        return couponMapper.selectById(c.getId());
    }

    public List<Coupon> listByMember(Long memberId) {
        LocalDateTime now = LocalDateTime.now();
        List<Coupon> list = couponMapper.selectList(new LambdaQueryWrapper<Coupon>()
                .eq(Coupon::getMemberId, memberId).orderByDesc(Coupon::getId));
        for (Coupon c : list) {
            if (c.getStatus() != null && c.getStatus() == 0 && c.getValidTo() != null && c.getValidTo().isBefore(now)) {
                c.setStatus(2);
                couponMapper.updateById(c);
            }
        }
        Member m = memberMapper.selectById(memberId);
        for (Coupon c : list) c.setMemberName(m == null ? null : m.getNickname());
        return list;
    }

    public List<Coupon> mine(LoginUser user) {
        if (user.memberId() == null) return List.of();
        return listByMember(user.memberId());
    }

    public List<Coupon> usable(Long memberId) {
        LocalDateTime now = LocalDateTime.now();
        return listByMember(memberId).stream()
                .filter(c -> c.getStatus() != null && c.getStatus() == 0
                        && !c.getValidFrom().isAfter(now) && !c.getValidTo().isBefore(now))
                .collect(Collectors.toList());
    }

    /** 校验并计算优惠券抵扣金额；门槛按账单原价判断，优惠不超过会员折后金额 */
    public CouponCalc calc(Long couponId, Long memberId, BigDecimal originalAmount, BigDecimal afterMemberAmount) {
        CouponCalc r = new CouponCalc();
        if (couponId == null) return r;
        Coupon c = couponMapper.selectById(couponId);
        if (c == null) throw new BizException("优惠券不存在");
        if (!java.util.Objects.equals(c.getMemberId(), memberId)) throw new BizException("该优惠券不属于当前会员");
        LocalDateTime now = LocalDateTime.now();
        if (c.getStatus() != null && c.getStatus() == 1) throw new BizException("优惠券已使用");
        if (c.getStatus() != null && c.getStatus() == 2 || c.getValidTo() == null || c.getValidTo().isBefore(now)) {
            throw new BizException("优惠券已过期");
        }
        if (c.getValidFrom() != null && c.getValidFrom().isAfter(now)) throw new BizException("优惠券尚未生效");
        if (originalAmount.compareTo(c.getMinAmount() == null ? ZERO : c.getMinAmount()) < 0) {
            throw new BizException("未达到优惠券使用门槛（满 " + c.getMinAmount() + " 元可用）");
        }
        BigDecimal discount;
        if (c.getDiscountType() != null && c.getDiscountType() == 2) {
            discount = afterMemberAmount.multiply(BigDecimal.ONE.subtract(c.getFaceValue())).setScale(2, RoundingMode.HALF_UP);
        } else {
            discount = c.getFaceValue() == null ? ZERO : c.getFaceValue();
        }
        if (discount.compareTo(afterMemberAmount) > 0) discount = afterMemberAmount;
        if (discount.compareTo(ZERO) < 0) discount = ZERO;
        r.setCoupon(c);
        r.setDiscount(discount.setScale(2, RoundingMode.HALF_UP));
        return r;
    }

    public void markUsed(Coupon coupon, Long billId) {
        if (coupon == null) return;
        coupon.setStatus(1);
        coupon.setUsedBillId(billId);
        coupon.setUsedAt(LocalDateTime.now());
        couponMapper.updateById(coupon);
    }
}
