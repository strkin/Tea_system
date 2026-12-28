package com.tearoom.service;

import com.tearoom.entity.PackageRule;
import com.tearoom.entity.PriceRule;
import com.tearoom.mapper.PackageRuleMapper;
import com.tearoom.mapper.PriceRuleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BillingServiceTest {
    private PriceRuleMapper priceRuleMapper;
    private PackageRuleMapper packageRuleMapper;
    private BillingService billingService;

    @BeforeEach
    void setUp() {
        priceRuleMapper = mock(PriceRuleMapper.class);
        packageRuleMapper = mock(PackageRuleMapper.class);
        billingService = new BillingService(priceRuleMapper, packageRuleMapper);

        PackageRule pkg = new PackageRule();
        pkg.setId(1L);
        pkg.setRoomId(1L);
        pkg.setPackageHours(new BigDecimal("4.0"));
        pkg.setPackagePrice(new BigDecimal("228.00"));
        pkg.setStepMinutes(30);
        pkg.setStepPrice(new BigDecimal("25.00"));
        pkg.setStartPrice(new BigDecimal("58.00"));
        pkg.setMinSpend(new BigDecimal("58.00"));
        pkg.setStatus(1);
        when(packageRuleMapper.selectOne(any())).thenReturn(pkg);

        when(priceRuleMapper.selectList(any())).thenReturn(List.of(
                rule(1, 1, LocalTime.of(8, 0), LocalTime.of(18, 0), "48.00"),
                rule(1, 2, LocalTime.of(18, 0), LocalTime.of(23, 0), "68.00"),
                rule(1, 1, LocalTime.of(23, 0), LocalTime.of(8, 0), "38.00"),
                rule(2, 2, LocalTime.of(8, 0), LocalTime.of(23, 0), "88.00"),
                rule(2, 1, LocalTime.of(23, 0), LocalTime.of(8, 0), "48.00")
        ));
    }

    private PriceRule rule(int dayType, int periodType, LocalTime s, LocalTime e, String price) {
        PriceRule r = new PriceRule();
        r.setRoomId(1L);
        r.setDayType(dayType);
        r.setPeriodType(periodType);
        r.setStartTime(s);
        r.setEndTime(e);
        r.setUnitPrice(new BigDecimal(price));
        r.setStatus(1);
        return r;
    }

    @Test
    void packagePlusStepAndMemberDiscount() {
        // 周二 19:00 核销，23:40 退厢，共 280 分钟；4 小时包段 228，超出 40 分钟按 30 分钟阶梯计 2 个单位 50，会员九折
        BillingService.CalcResult r = billingService.calc(1L,
                LocalDateTime.of(2026, 12, 29, 19, 0),
                LocalDateTime.of(2026, 12, 29, 23, 40), true, new BigDecimal("0.90"));
        assertTrue(r.isPackageUsed());
        assertEquals(280, r.getTotalMinutes());
        assertEquals(2, r.getSegments().size());
        assertEquals(0, new BigDecimal("278.00").compareTo(r.getOriginalAmount()));
        assertEquals(0, new BigDecimal("27.80").compareTo(r.getMemberDiscount()));
        assertEquals(0, new BigDecimal("250.20").compareTo(r.getPayableAmount()));
    }

    @Test
    void timeOfDaySplittingAcrossBoundary() {
        // 周二 17:00-20:00：17-18 闲时 48 + 18-20 忙时 68*2 = 184
        BillingService.CalcResult r = billingService.calc(1L,
                LocalDateTime.of(2026, 12, 29, 17, 0),
                LocalDateTime.of(2026, 12, 29, 20, 0), false, BigDecimal.ONE);
        assertFalse(r.isPackageUsed());
        assertEquals(2, r.getSegments().size());
        assertEquals(0, new BigDecimal("184.00").compareTo(r.getOriginalAmount()));
    }

    @Test
    void weekendAndStartPriceFloor() {
        // 周六 15:00-17:00 非包段：88*2=176
        BillingService.CalcResult weekend = billingService.calc(1L,
                LocalDateTime.of(2027, 1, 2, 15, 0),
                LocalDateTime.of(2027, 1, 2, 17, 0), false, BigDecimal.ONE);
        assertEquals(0, new BigDecimal("176.00").compareTo(weekend.getOriginalAmount()));

        // 周二 09:00-09:30 闲时 24 元，低于起步价 58 元，补差 34 元
        BillingService.CalcResult shortStay = billingService.calc(1L,
                LocalDateTime.of(2026, 12, 29, 9, 0),
                LocalDateTime.of(2026, 12, 29, 9, 30), false, BigDecimal.ONE);
        assertEquals(0, new BigDecimal("58.00").compareTo(shortStay.getOriginalAmount()));
        assertTrue(shortStay.getSegments().stream().anyMatch(s -> s.getSegmentType() == 4 && s.getAmount().compareTo(new BigDecimal("34.00")) == 0));
    }

    @Test
    void crossMidnightUsesSingleContinuousWindow() {
        // 周三 23:30 至周四 01:10：按周三 23:00-08:00 的 38 元/时连续计 100 分钟 = 63.33
        BillingService.CalcResult r = billingService.calc(1L,
                LocalDateTime.of(2026, 12, 30, 23, 30),
                LocalDateTime.of(2026, 12, 31, 1, 10), false, BigDecimal.ONE);
        assertEquals(100, r.getTotalMinutes());
        assertEquals(0, new BigDecimal("63.33").compareTo(r.getOriginalAmount()));
    }
}
