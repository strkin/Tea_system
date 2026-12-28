package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.Dates;
import com.tearoom.entity.PackageRule;
import com.tearoom.entity.PriceRule;
import com.tearoom.mapper.PackageRuleMapper;
import com.tearoom.mapper.PriceRuleMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 计费引擎：时间轴切分 → 逐段计价 / 包段抵扣 + 阶梯加收 → 起步价与最低消费取高 → 会员折扣。
 */
@Service
@RequiredArgsConstructor
public class BillingService {
    private final PriceRuleMapper priceRuleMapper;
    private final PackageRuleMapper packageRuleMapper;

    public static final BigDecimal ZERO = new BigDecimal("0.00");

    @Data
    public static class CalcSegment {
        private Integer segmentType;       // 1分时 2包段 3阶梯 4起步价补差
        private LocalDateTime segmentStart;
        private LocalDateTime segmentEnd;
        private Integer periodType;
        private BigDecimal unitPrice;
        private int durationMinutes;
        private BigDecimal amount;
        private Integer sortNo;
    }

    @Data
    public static class CalcResult {
        private List<CalcSegment> segments = new ArrayList<>();
        private BigDecimal originalAmount = ZERO;
        private BigDecimal memberDiscount = ZERO;
        private BigDecimal payableAmount = ZERO;
        private int totalMinutes;
        private boolean packageUsed;
        private BigDecimal discountRate;
    }

    public PackageRule getPackageRule(Long roomId) {
        return packageRuleMapper.selectOne(new LambdaQueryWrapper<PackageRule>()
                .eq(PackageRule::getRoomId, roomId).eq(PackageRule::getStatus, 1).last("limit 1"));
    }

    public List<PriceRule> getPriceRules(Long roomId) {
        return priceRuleMapper.selectList(new LambdaQueryWrapper<PriceRule>()
                .eq(PriceRule::getRoomId, roomId).eq(PriceRule::getStatus, 1)
                .orderByAsc(PriceRule::getDayType, PriceRule::getStartTime));
    }

    /**
     * @param usePackage 是否使用包段价（勾选且包厢存在有效包段规则时生效）
     * @param discountRate 会员折扣率，1.00 为不打折
     */
    public CalcResult calc(Long roomId, LocalDateTime start, LocalDateTime end, boolean usePackage, BigDecimal discountRate) {
        if (start == null || end == null) throw new BizException("缺少计费起止时间");
        if (!end.isAfter(start)) throw new BizException("退厢时间必须晚于开始时间");
        int totalMinutes = Dates.minutesBetween(start, end);
        if (totalMinutes <= 0) throw new BizException("使用时长必须大于 0 分钟");

        PackageRule pkg = getPackageRule(roomId);
        List<PriceRule> rules = getPriceRules(roomId);
        BigDecimal rate = discountRate == null ? BigDecimal.ONE : discountRate;

        CalcResult res = new CalcResult();
        res.setDiscountRate(rate);
        res.setTotalMinutes(totalMinutes);

        boolean packageAvailable = pkg != null && pkg.getPackageHours() != null && pkg.getPackageHours().doubleValue() > 0;
        if (usePackage && packageAvailable) {
            res.setPackageUsed(true);
            calcPackage(res, pkg, start, end, totalMinutes);
        } else {
            calcByTimeOfDay(res, rules, start, end);
        }

        BigDecimal subtotal = res.getSegments().stream().map(CalcSegment::getAmount)
                .reduce(ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        BigDecimal floor = ZERO;
        if (pkg != null) {
            BigDecimal sp = pkg.getStartPrice() == null ? ZERO : pkg.getStartPrice();
            BigDecimal mp = pkg.getMinSpend() == null ? ZERO : pkg.getMinSpend();
            floor = sp.max(mp).setScale(2, RoundingMode.HALF_UP);
        }
        BigDecimal original = subtotal;
        if (floor.compareTo(ZERO) > 0 && subtotal.compareTo(floor) < 0) {
            CalcSegment seg = new CalcSegment();
            seg.setSegmentType(4);
            seg.setDurationMinutes(0);
            seg.setAmount(floor.subtract(subtotal));
            seg.setSegmentStart(start);
            seg.setSegmentEnd(end);
            res.getSegments().add(seg);
            original = floor;
        }
        res.setOriginalAmount(original);
        BigDecimal discount = original.multiply(BigDecimal.ONE.subtract(rate)).setScale(2, RoundingMode.HALF_UP);
        if (discount.compareTo(ZERO) < 0) discount = ZERO;
        res.setMemberDiscount(discount);
        res.setPayableAmount(original.subtract(discount).setScale(2, RoundingMode.HALF_UP));
        for (int i = 0; i < res.getSegments().size(); i++) res.getSegments().get(i).setSortNo(i + 1);
        return res;
    }

    private void calcPackage(CalcResult res, PackageRule pkg, LocalDateTime start, LocalDateTime end, int totalMinutes) {
        int packageMinutes = pkg.getPackageHours().multiply(new BigDecimal("60")).setScale(0, RoundingMode.HALF_UP).intValue();
        int stepMinutes = pkg.getStepMinutes() == null || pkg.getStepMinutes() <= 0 ? 30 : pkg.getStepMinutes();
        BigDecimal stepPrice = pkg.getStepPrice() == null ? ZERO : pkg.getStepPrice();
        BigDecimal packagePrice = pkg.getPackagePrice() == null ? ZERO : pkg.getPackagePrice();

        CalcSegment pkgSeg = new CalcSegment();
        pkgSeg.setSegmentType(2);
        pkgSeg.setDurationMinutes(Math.min(totalMinutes, packageMinutes));
        pkgSeg.setAmount(packagePrice.setScale(2, RoundingMode.HALF_UP));
        if (totalMinutes <= packageMinutes) {
            pkgSeg.setSegmentStart(start);
            pkgSeg.setSegmentEnd(end);
        } else {
            pkgSeg.setSegmentStart(start);
            pkgSeg.setSegmentEnd(start.plusMinutes(packageMinutes));
        }
        res.getSegments().add(pkgSeg);

        int extra = totalMinutes - packageMinutes;
        if (extra > 0) {
            int units = (extra + stepMinutes - 1) / stepMinutes;
            CalcSegment step = new CalcSegment();
            step.setSegmentType(3);
            step.setSegmentStart(start.plusMinutes(packageMinutes));
            step.setSegmentEnd(end);
            step.setDurationMinutes(extra);
            step.setUnitPrice(stepPrice);
            step.setAmount(stepPrice.multiply(new BigDecimal(units)).setScale(2, RoundingMode.HALF_UP));
            res.getSegments().add(step);
        }
    }

    private void calcByTimeOfDay(CalcResult res, List<PriceRule> rules, LocalDateTime start, LocalDateTime end) {
        if (rules == null || rules.isEmpty()) throw new BizException("该包厢尚未配置分时价格规则");
        LocalDate d0 = start.toLocalDate().minusDays(1);
        LocalDate d1 = end.minusSeconds(1).toLocalDate();
        List<CalcSegment> raw = new ArrayList<>();
        for (LocalDate d = d0; !d.isAfter(d1); d = d.plusDays(1)) {
            int dayType = (d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY) ? 2 : 1;
            for (PriceRule r : rules) {
                if (r.getDayType() == null || r.getDayType() != dayType) continue;
                LocalTime st = r.getStartTime();
                LocalTime et = r.getEndTime();
                LocalDateTime ws = LocalDateTime.of(d, st);
                LocalDateTime we;
                if (et.isAfter(st)) {
                    we = LocalDateTime.of(d, et);
                } else {
                    we = LocalDateTime.of(d.plusDays(1), et);
                }
                LocalDateTime s = ws.isAfter(start) ? ws : start;
                LocalDateTime e = we.isBefore(end) ? we : end;
                if (!s.isBefore(e)) continue;
                int mins = (int) (Duration.between(s, e).getSeconds() / 60);
                if (mins <= 0) continue;
                BigDecimal price = r.getUnitPrice() == null ? ZERO : r.getUnitPrice();
                BigDecimal amt = price.multiply(new BigDecimal(mins)).divide(new BigDecimal("60"), 2, RoundingMode.HALF_UP);
                CalcSegment seg = new CalcSegment();
                seg.setSegmentType(1);
                seg.setSegmentStart(s);
                seg.setSegmentEnd(e);
                seg.setPeriodType(r.getPeriodType());
                seg.setUnitPrice(price);
                seg.setDurationMinutes(mins);
                seg.setAmount(amt);
                raw.add(seg);
            }
        }
        raw.sort(Comparator.comparing(CalcSegment::getSegmentStart));
        // 合并相邻且同时段类型、同单价的片段
        for (CalcSegment seg : raw) {
            if (!res.getSegments().isEmpty()) {
                CalcSegment last = res.getSegments().get(res.getSegments().size() - 1);
                boolean same = last.getSegmentEnd().equals(seg.getSegmentStart())
                        && java.util.Objects.equals(last.getPeriodType(), seg.getPeriodType())
                        && last.getUnitPrice().compareTo(seg.getUnitPrice()) == 0;
                if (same) {
                    last.setSegmentEnd(seg.getSegmentEnd());
                    last.setDurationMinutes(last.getDurationMinutes() + seg.getDurationMinutes());
                    last.setAmount(last.getAmount().add(seg.getAmount()));
                    continue;
                }
            }
            res.getSegments().add(seg);
        }
        if (res.getSegments().isEmpty()) throw new BizException("所选时段不在包厢的可计费时段内，请检查价格规则");
    }
}
