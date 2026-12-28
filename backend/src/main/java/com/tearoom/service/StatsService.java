package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.Dates;
import com.tearoom.entity.*;
import com.tearoom.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
@RequiredArgsConstructor
public class StatsService {
    private final BillMapper billMapper;
    private final UsageSessionMapper sessionMapper;
    private final RoomMapper roomMapper;
    private final MemberMapper memberMapper;
    private final WalletTransactionMapper walletMapper;

    public Map<String, Object> overview(String fromS, String toS) {
        LocalDate to = Dates.parseDate(toS);
        LocalDate from = Dates.parseDate(fromS);
        if (to == null) to = LocalDate.now();
        if (from == null) from = to.minusDays(6);
        if (from.isAfter(to)) { LocalDate t = from; from = to; to = t; }
        LocalDateTime start = from.atStartOfDay();
        LocalDateTime end = to.plusDays(1).atStartOfDay();

        List<Bill> bills = billMapper.selectList(new LambdaQueryWrapper<Bill>()
                .eq(Bill::getPayStatus, 1).ge(Bill::getSettledAt, start).lt(Bill::getSettledAt, end));
        BigDecimal totalRevenue = bills.stream().map(b -> b.getPaidAmount() == null ? BigDecimal.ZERO : b.getPaidAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        int orderCount = bills.size();
        BigDecimal avgTicket = orderCount == 0 ? BigDecimal.ZERO : totalRevenue.divide(new BigDecimal(orderCount), 2, RoundingMode.HALF_UP);

        // 每日营收
        TreeMap<LocalDate, BigDecimal> daily = new TreeMap<>();
        TreeMap<LocalDate, Integer> dailyOrders = new TreeMap<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) { daily.put(d, BigDecimal.ZERO); dailyOrders.put(d, 0); }
        for (Bill b : bills) {
            if (b.getSettledAt() == null || b.getPaidAmount() == null) continue;
            LocalDate d = b.getSettledAt().toLocalDate();
            if (daily.containsKey(d)) {
                daily.put(d, daily.get(d).add(b.getPaidAmount()));
                dailyOrders.put(d, dailyOrders.get(d) + 1);
            }
        }
        List<Map<String, Object>> dailyRevenue = new ArrayList<>();
        DateTimeFormatter md = DateTimeFormatter.ofPattern("MM-dd");
        for (LocalDate d : daily.keySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", d.format(md));
            m.put("revenue", daily.get(d).setScale(2, RoundingMode.HALF_UP));
            m.put("orders", dailyOrders.get(d));
            dailyRevenue.add(m);
        }

        // 使用中的计时记录（区间内）
        List<UsageSession> sessions = sessionMapper.selectList(new LambdaQueryWrapper<UsageSession>()
                .ge(UsageSession::getCheckinTime, start).lt(UsageSession::getCheckinTime, end));
        int[] hourly = new int[24];
        for (UsageSession s : sessions) {
            if (s.getCheckinTime() != null) hourly[s.getCheckinTime().getHour()]++;
        }
        List<Map<String, Object>> hourlyHeat = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("hour", String.format("%02d", h));
            m.put("count", hourly[h]);
            hourlyHeat.add(m);
        }

        // 包厢利用率（按营业时段 08:00-23:00，每日 900 分钟）
        Map<Long, Integer> usedMinutes = new HashMap<>();
        for (UsageSession s : sessions) {
            if (s.getCheckoutTime() == null) continue;
            int mins = Dates.minutesBetween(s.getCheckinTime(), s.getCheckoutTime());
            usedMinutes.merge(s.getRoomId(), mins, Integer::sum);
        }
        long days = java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1;
        int available = (int) (days * 15 * 60);
        List<Map<String, Object>> roomUtil = new ArrayList<>();
        List<Room> rooms = roomMapper.selectList(new LambdaQueryWrapper<Room>().orderByAsc(Room::getSortNo));
        for (Room r : rooms) {
            int used = usedMinutes.getOrDefault(r.getId(), 0);
            double rate = available == 0 ? 0 : Math.min(100.0, used * 100.0 / available);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("roomId", r.getId());
            m.put("roomName", r.getRoomName());
            m.put("usedHours", Math.round(used / 60.0 * 10) / 10.0);
            m.put("rate", Math.round(rate * 10) / 10.0);
            roomUtil.add(m);
        }

        // 储值消耗
        List<WalletTransaction> txns = walletMapper.selectList(new LambdaQueryWrapper<WalletTransaction>()
                .eq(WalletTransaction::getTxnType, 3).ge(WalletTransaction::getCreatedAt, start).lt(WalletTransaction::getCreatedAt, end));
        BigDecimal storedConsumed = txns.stream()
                .map(t -> nz(t.getAmount()).add(nz(t.getGiftAmount())))
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);

        // 复购率
        Map<Long, Integer> buyerCounts = new HashMap<>();
        for (Bill b : bills) buyerCounts.merge(b.getMemberId(), 1, Integer::sum);
        long repeat = buyerCounts.values().stream().filter(c -> c >= 2).count();
        double repurchaseRate = buyerCounts.isEmpty() ? 0 : Math.round(repeat * 1000.0 / buyerCounts.size()) / 10.0;

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("from", from.toString());
        res.put("to", to.toString());
        res.put("totalRevenue", totalRevenue);
        res.put("orderCount", orderCount);
        res.put("avgTicket", avgTicket);
        res.put("storedValueConsumed", storedConsumed);
        res.put("repurchaseRate", repurchaseRate);
        res.put("memberCount", memberMapper.selectCount(null));
        res.put("dailyRevenue", dailyRevenue);
        res.put("hourlyHeat", hourlyHeat);
        res.put("roomUtilization", roomUtil);
        return res;
    }

    private static BigDecimal nz(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
}
