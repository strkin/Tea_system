package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.Dates;
import com.tearoom.common.LoginUser;
import com.tearoom.entity.Booking;
import com.tearoom.entity.Member;
import com.tearoom.entity.PackageRule;
import com.tearoom.entity.PriceRule;
import com.tearoom.entity.Room;
import com.tearoom.mapper.BookingMapper;
import com.tearoom.mapper.MemberMapper;
import com.tearoom.mapper.PackageRuleMapper;
import com.tearoom.mapper.PriceRuleMapper;
import com.tearoom.mapper.RoomMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * 基于注意力机制的包厢推荐。
 *
 * 思路（轻量级自注意力 / 键值注意力，纯 Java 实现，不依赖深度学习框架）：
 *  1. 特征空间：包厢特征（类型、容量、设备标签、具体包厢、价格档位）+ 场景特征（时段、工作日/周末、时长档、是否包段）。
 *  2. 把会员每次历史订厢编码为 Key（包厢特征 + 场景特征）与 Value（包厢特征）。
 *  3. 查询向量 Query：可选的目标到店时间场景（未指定时取最近订厢场景）。
 *  4. 第一层注意力：对历史记录做 softmax(Query·Key) 加权，得到该会员的偏好向量（近期、场景相近的历史权重更高）。
 *  5. 第二层注意力：对每个候选包厢，用 softmax(候选包厢·历史 Key) 聚焦最相关的历史，计算场景相关的历史契合度。
 *  6. 综合得分 = 偏好契合度 + 场景注意力契合度 + 近 30 天人气先验；无历史的新会员走“人气 + 空间 + 价格”冷启动。
 */
@Service
@RequiredArgsConstructor
public class RecommendService {
    private final RoomMapper roomMapper;
    private final BookingMapper bookingMapper;
    private final PriceRuleMapper priceRuleMapper;
    private final PackageRuleMapper packageRuleMapper;
    private final MemberMapper memberMapper;

    private static final String[] ROOM_TYPES = {"小包", "中包", "大包"};
    private static final String[] SLOT_LABELS = {"上午", "下午", "晚间", "深夜"};
    private static final Set<String> GENERIC_TAGS = Set.of("茶桌", "茶具", "空调");
    private static final double TEMP_HISTORY = 0.45;
    private static final double TEMP_CANDIDATE = 0.40;
    private static final int MAX_HISTORY = 30;
    private static final DateTimeFormatter MDHM = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    public Map<String, Object> recommend(LoginUser user, Long memberIdParam, String startTimeStr, Integer limitParam) {
        Long memberId = user.isCustomer() ? user.memberId() : memberIdParam;
        if (memberId == null) throw new BizException("请选择要推荐的会员");
        Member member = memberMapper.selectById(memberId);
        if (member == null) throw new BizException("会员不存在");
        int limit = limitParam == null ? 3 : Math.max(1, Math.min(10, limitParam));
        LocalDateTime targetTime = Dates.parse(startTimeStr);
        LocalDateTime now = LocalDateTime.now();

        List<Room> allRooms = roomMapper.selectList(new LambdaQueryWrapper<Room>().orderByAsc(Room::getSortNo));
        List<Room> candidates = new ArrayList<>();
        for (Room r : allRooms) if (r.getStatus() == null || r.getStatus() != 3) candidates.add(r);

        // ---------- 价格信息与价格档位 ----------
        Map<Long, BigDecimal> minPrice = new HashMap<>();
        for (PriceRule pr : priceRuleMapper.selectList(new LambdaQueryWrapper<PriceRule>().eq(PriceRule::getStatus, 1))) {
            if (pr.getUnitPrice() != null) minPrice.merge(pr.getRoomId(), pr.getUnitPrice(), BigDecimal::min);
        }
        Map<Long, BigDecimal> pkgPrice = new HashMap<>();
        for (PackageRule pk : packageRuleMapper.selectList(new LambdaQueryWrapper<PackageRule>().eq(PackageRule::getStatus, 1))) {
            if (pk.getPackagePrice() != null) pkgPrice.putIfAbsent(pk.getRoomId(), pk.getPackagePrice());
        }
        BigDecimal minP = null, maxP = null;
        for (Room r : allRooms) {
            BigDecimal p = minPrice.get(r.getId());
            if (p == null) continue;
            if (minP == null || p.compareTo(minP) < 0) minP = p;
            if (maxP == null || p.compareTo(maxP) > 0) maxP = p;
        }

        // ---------- 历史订厢（已支付 / 已核销 / 已完成） ----------
        List<Booking> history = bookingMapper.selectList(new LambdaQueryWrapper<Booking>()
                .eq(Booking::getMemberId, memberId)
                .in(Booking::getStatus, Arrays.asList(1, 2, 3))
                .orderByDesc(Booking::getStartTime)
                .last("limit " + MAX_HISTORY));
        int n = history.size();

        // ---------- 特征空间 ----------
        Set<String> equipSet = new TreeSet<>();
        for (Room r : allRooms) equipSet.addAll(splitEquip(r.getEquipment()));
        List<String> equipVocab = new ArrayList<>(equipSet);
        Map<String, Integer> equipIdx = new HashMap<>();
        for (int i = 0; i < equipVocab.size(); i++) equipIdx.put(equipVocab.get(i), i);
        Map<Long, Integer> roomIdx = new HashMap<>();
        for (int i = 0; i < allRooms.size(); i++) roomIdx.put(allRooms.get(i).getId(), i);

        int offType = 0;
        int offCap = offType + ROOM_TYPES.length;
        int offEquip = offCap + 1;
        int offRoom = offEquip + equipVocab.size();
        int offPrice = offRoom + allRooms.size();
        int offSlot = offPrice + 1;
        int offWeekend = offSlot + SLOT_LABELS.length;
        int offDur = offWeekend + 1;
        int offPkg = offDur + 3;
        int dim = offPkg + 1;

        double[][] roomVec = new double[allRooms.size()][dim];
        for (int i = 0; i < allRooms.size(); i++) {
            Room r = allRooms.get(i);
            double[] v = new double[dim];
            v[offType + typeIndex(r.getRoomType())] = 1.25;
            int cap = r.getCapacity() == null ? 4 : r.getCapacity();
            v[offCap] = Math.min(1.0, cap / 12.0) * 0.65;
            for (String tag : splitEquip(r.getEquipment())) {
                Integer idx = equipIdx.get(tag);
                if (idx != null) v[offEquip + idx] = 0.55;
            }
            v[offRoom + i] = 0.95;
            v[offPrice] = priceLevel(minPrice.get(r.getId()), minP, maxP) * 0.5;
            normalize(v);
            roomVec[i] = v;
        }

        double[][] ctxVec = new double[n][];
        double[][] keyVec = new double[n][];
        int[] histRoomIdx = new int[n];
        double[] daysAgo = new double[n];
        for (int i = 0; i < n; i++) {
            Booking b = history.get(i);
            histRoomIdx[i] = roomIdx.getOrDefault(b.getRoomId(), -1);
            int mins = b.getStartTime() != null && b.getEndTime() != null ? Dates.minutesBetween(b.getStartTime(), b.getEndTime()) : 120;
            ctxVec[i] = contextVec(b.getStartTime(), mins, b.getUsePackage() != null && b.getUsePackage() == 1, dim, offSlot, offWeekend, offDur, offPkg);
            double[] k = new double[dim];
            if (histRoomIdx[i] >= 0) addScaled(k, roomVec[histRoomIdx[i]], 1.0);
            addScaled(k, ctxVec[i], 0.65);
            normalize(k);
            keyVec[i] = k;
            daysAgo[i] = b.getStartTime() == null ? 60 : Math.max(0, Duration.between(b.getStartTime(), now).toHours() / 24.0);
        }

        // ---------- 查询向量与历史注意力权重 ----------
        double[] query = new double[dim];
        if (n > 0) {
            double[] recent = new double[dim];
            int rc = Math.min(3, n);
            for (int i = 0; i < rc; i++) addScaled(recent, ctxVec[i], 1.0 / rc);
            normalize(recent);
            if (targetTime != null) {
                double[] targetCtx = contextVec(targetTime, 120, false, dim, offSlot, offWeekend, offDur, offPkg);
                addScaled(query, targetCtx, 0.75);
                addScaled(query, recent, 0.25);
            } else {
                addScaled(query, recent, 1.0);
            }
            normalize(query);
        }

        double[] alpha = new double[n];
        if (n > 0) {
            double[] energy = new double[n];
            for (int i = 0; i < n; i++) {
                energy[i] = 3.2 * dot(query, keyVec[i]) + 0.35 * Math.exp(-daysAgo[i] / 45.0);
            }
            alpha = softmax(energy, TEMP_HISTORY);
        }

        double[] pref = new double[dim];
        for (int i = 0; i < n; i++) if (histRoomIdx[i] >= 0) addScaled(pref, roomVec[histRoomIdx[i]], alpha[i]);
        normalize(pref);

        // ---------- 会员画像 ----------
        Map<String, Double> typeWeight = new LinkedHashMap<>();
        Map<String, Integer> slotCount = new LinkedHashMap<>();
        Map<Long, Integer> roomCount = new HashMap<>();
        Map<String, Double> tagWeight = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            Booking b = history.get(i);
            String slot = slotLabel(b.getStartTime());
            slotCount.merge(slot, 1, Integer::sum);
            if (histRoomIdx[i] >= 0) {
                Room r = allRooms.get(histRoomIdx[i]);
                typeWeight.merge(r.getRoomType() == null ? "中包" : r.getRoomType(), alpha[i], Double::sum);
                roomCount.merge(r.getId(), 1, Integer::sum);
                for (String tag : splitEquip(r.getEquipment())) {
                    if (!GENERIC_TAGS.contains(tag)) tagWeight.merge(tag, alpha[i], Double::sum);
                }
            }
        }
        String favType = null;
        double favTypeW = 0;
        for (Map.Entry<String, Double> e : typeWeight.entrySet()) {
            if (e.getValue() > favTypeW) { favTypeW = e.getValue(); favType = e.getKey(); }
        }
        String favSlot = null;
        int favSlotCnt = 0;
        for (Map.Entry<String, Integer> e : slotCount.entrySet()) {
            if (e.getValue() > favSlotCnt) { favSlotCnt = e.getValue(); favSlot = e.getKey(); }
        }
        List<String> prefTags = new ArrayList<>();
        tagWeight.entrySet().stream()
                .filter(e -> e.getValue() >= 0.10)
                .sorted((a, b) -> Double.compare(b.getValue(), a.getValue()))
                .forEach(e -> prefTags.add(e.getKey()));

        // 最高注意力的历史记录（用于展示注意力聚焦）
        List<Map<String, Object>> focus = new ArrayList<>();
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < n; i++) order.add(i);
        final double[] alphaRef = alpha;
        order.sort((a, b) -> Double.compare(alphaRef[b], alphaRef[a]));
        for (int k = 0; k < Math.min(3, order.size()); k++) {
            int i = order.get(k);
            Booking b = history.get(i);
            Integer ri = histRoomIdx[i];
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("roomName", ri >= 0 ? allRooms.get(ri).getRoomName() : "—");
            f.put("startTime", b.getStartTime() == null ? null : b.getStartTime().format(MDHM));
            f.put("weight", round(alpha[i], 3));
            focus.add(f);
        }

        // ---------- 近 30 天人气 ----------
        Map<Long, Integer> popCount = new HashMap<>();
        List<Booking> recentAll = bookingMapper.selectList(new LambdaQueryWrapper<Booking>()
                .in(Booking::getStatus, Arrays.asList(1, 2, 3))
                .ge(Booking::getStartTime, now.minusDays(30)));
        int maxPop = 0;
        for (Booking b : recentAll) {
            int c = popCount.merge(b.getRoomId(), 1, Integer::sum);
            if (c > maxPop) maxPop = c;
        }

        // ---------- 候选包厢打分 ----------
        List<Candidate> cands = new ArrayList<>();
        for (int i = 0; i < allRooms.size(); i++) {
            Room r = allRooms.get(i);
            if (r.getStatus() != null && r.getStatus() == 3) continue;
            double[] rv = roomVec[i];
            int pc = popCount.getOrDefault(r.getId(), 0);
            double popNorm = maxPop == 0 ? 0 : Math.min(1.0, pc / (double) maxPop);
            double prefScore = 0, attnFit = 0, raw;
            if (n == 0) {
                double midCap = 1.0 - Math.min(1.0, Math.abs((r.getCapacity() == null ? 4 : r.getCapacity()) - 6.0) / 6.0);
                double access = 1.0 - Math.abs(priceLevel(minPrice.get(r.getId()), minP, maxP) - 0.45);
                raw = 0.72 * popNorm + 0.18 * midCap + 0.10 * access;
            } else {
                prefScore = Math.max(0, dot(pref, rv));
                double[] betaEnergy = new double[n];
                for (int j = 0; j < n; j++) betaEnergy[j] = 2.6 * dot(rv, keyVec[j]);
                double[] beta = softmax(betaEnergy, TEMP_CANDIDATE);
                double acc = 0, wSum = 0;
                for (int j = 0; j < n; j++) {
                    if (histRoomIdx[j] >= 0) {
                        acc += beta[j] * Math.max(0, dot(rv, roomVec[histRoomIdx[j]]));
                        wSum += beta[j];
                    }
                }
                attnFit = wSum > 0 ? acc / wSum : 0;
                raw = 0.55 * prefScore + 0.25 * attnFit + 0.20 * popNorm;
            }

            int used = roomCount.getOrDefault(r.getId(), 0);
            boolean sameType = favType != null && favType.equals(r.getRoomType());
            List<String> equip = splitEquip(r.getEquipment());
            List<String> matchedTags = new ArrayList<>();
            for (String t : prefTags) if (equip.contains(t) && matchedTags.size() < 2) matchedTags.add(t);

            Candidate c = new Candidate();
            c.room = r;
            c.prefScore = prefScore;
            c.attnFit = attnFit;
            c.popNorm = popNorm;
            c.raw = raw;
            c.used = used;
            c.sameType = sameType;
            c.matchedTags = matchedTags;
            c.popCount = pc;

            List<String> tags = new ArrayList<>();
            StringBuilder reason = new StringBuilder();
            if (n == 0) {
                reason.append("新客精选：近 30 天预订 ").append(pc).append(" 次");
                if (matchedTags.isEmpty() && r.getEquipment() != null && !r.getEquipment().isBlank()) {
                    // 新客无偏好标签时补充空间描述
                    reason.append("，可坐 ").append(r.getCapacity() == null ? 4 : r.getCapacity()).append(" 人");
                }
                if (popNorm >= 0.55) tags.add("人气之选");
                tags.add("新客优选");
                if (r.getCapacity() != null && r.getCapacity() >= 8) tags.add("空间宽敞");
            } else {
                if (used > 0) reason.append("你已预订过 ").append(used).append(" 次");
                else if (sameType) reason.append("与你常订的").append(favType).append("一致");
                else if (favType != null) {
                    int fc = typeCapacity(favType);
                    reason.append((r.getCapacity() == null ? 4 : r.getCapacity()) >= fc
                            ? "比常订的" + favType + "更宽敞" : "比常订的" + favType + "更紧凑");
                } else {
                    reason.append("可坐 ").append(r.getCapacity() == null ? 4 : r.getCapacity()).append(" 人");
                }
                if (!matchedTags.isEmpty()) reason.append("，配有").append(String.join("、", matchedTags));
                else if (pc > 0) reason.append("，近 30 天预订 ").append(pc).append(" 次");
                else reason.append("，可坐 ").append(r.getCapacity() == null ? 4 : r.getCapacity()).append(" 人");

                if (used > 0) tags.add("常订包厢");
                if (sameType) tags.add("偏好" + r.getRoomType());
                if (!matchedTags.isEmpty()) tags.add("含" + matchedTags.get(0));
                if (popNorm >= 0.55 && tags.size() < 3) tags.add("近 30 天热门");
            }
            c.reason = reason.toString();
            c.tags = tags.size() > 3 ? tags.subList(0, 3) : tags;
            cands.add(c);
        }

        // 按原始得分排序，再做轻度多样性重排（连续推荐同类型时略降权）
        cands.sort(Comparator.comparingDouble((Candidate x) -> x.raw).reversed());
        List<Candidate> picked = new ArrayList<>();
        List<Candidate> pool = new ArrayList<>(cands);
        while (picked.size() < limit && !pool.isEmpty()) {
            Candidate best = null;
            double bestAdj = -1e9;
            for (Candidate c : pool) {
                long same = picked.stream().filter(p -> Objects.equals(p.room.getRoomType(), c.room.getRoomType())).count();
                double adj = c.raw - 0.055 * same;
                if (adj > bestAdj) { bestAdj = adj; best = c; }
            }
            pool.remove(best);
            best.finalRaw = bestAdj;
            picked.add(best);
        }

        List<Map<String, Object>> items = new ArrayList<>();
        for (Candidate c : picked) {
            Room r = c.room;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("roomId", r.getId());
            m.put("roomNo", r.getRoomNo());
            m.put("roomName", r.getRoomName());
            m.put("roomType", r.getRoomType());
            m.put("capacity", r.getCapacity());
            m.put("equipment", r.getEquipment());
            m.put("status", r.getStatus());
            m.put("priceFrom", minPrice.get(r.getId()) == null ? null : minPrice.get(r.getId()).setScale(2, RoundingMode.HALF_UP));
            m.put("packagePrice", pkgPrice.get(r.getId()) == null ? null : pkgPrice.get(r.getId()).setScale(2, RoundingMode.HALF_UP));
            double match = 55.0 + 42.0 * Math.min(1.0, Math.max(0.0, c.finalRaw));
            m.put("match", round(Math.min(99.0, match), 1));
            m.put("reason", c.reason);
            m.put("tags", c.tags);
            Map<String, Object> factors = new LinkedHashMap<>();
            factors.put("preference", round(c.prefScore, 3));
            factors.put("historyAttention", round(c.attnFit, 3));
            factors.put("popularity", round(c.popNorm, 3));
            m.put("factors", factors);
            items.add(m);
        }

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("memberId", memberId);
        profile.put("nickname", member.getNickname());
        profile.put("historyCount", n);
        profile.put("coldStart", n == 0);
        profile.put("favoriteType", favType);
        profile.put("favoriteTypeWeight", favType == null ? 0 : round(favTypeW, 3));
        profile.put("favoriteSlot", favSlot);
        profile.put("favoriteSlotCount", favSlotCnt);
        profile.put("topTags", prefTags.size() > 3 ? prefTags.subList(0, 3) : prefTags);
        profile.put("contextLabel", targetTime == null ? null : targetTime.format(MDHM));
        StringBuilder desc = new StringBuilder();
        if (n == 0) {
            desc.append("暂无历史订厢记录，已按近 30 天人气与包厢空间为你精选");
        } else {
            desc.append("根据你最近 ").append(n).append(" 次订厢记录");
            if (favSlot != null && favType != null) {
                desc.append("，你更常选择「").append(favSlot).append("时段 · ").append(favType).append("」");
            } else if (favSlot != null) {
                desc.append("，你更常选择「").append(favSlot).append("时段」");
            } else if (favType != null) {
                desc.append("，你更常选择「").append(favType).append("」");
            }
            if (!prefTags.isEmpty()) desc.append("，常用设施：").append(String.join("、", prefTags.subList(0, Math.min(3, prefTags.size()))));
        }
        profile.put("description", desc.toString());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("model", "attention");
        res.put("profile", profile);
        res.put("attentionFocus", focus);
        res.put("items", items);
        return res;
    }

    // ==================== 特征与数学工具 ====================

    private static final class Candidate {
        Room room;
        double prefScore, attnFit, popNorm, raw, finalRaw;
        int used, popCount;
        boolean sameType;
        List<String> matchedTags;
        String reason;
        List<String> tags;
    }

    private static List<String> splitEquip(String equipment) {
        if (equipment == null || equipment.isBlank()) return List.of();
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (String s : equipment.split("[、,，/]")) {
            String t = s.trim();
            if (!t.isEmpty()) set.add(t);
        }
        return new ArrayList<>(set);
    }

    private static int typeIndex(String roomType) {
        for (int i = 0; i < ROOM_TYPES.length; i++) if (ROOM_TYPES[i].equals(roomType)) return i;
        return 1;
    }

    private static int typeCapacity(String roomType) {
        if ("小包".equals(roomType)) return 4;
        if ("大包".equals(roomType)) return 10;
        return 6;
    }

    private static int slotIndex(LocalDateTime t) {
        if (t == null) return 1;
        int h = t.getHour();
        if (h >= 8 && h < 12) return 0;
        if (h >= 12 && h < 18) return 1;
        if (h >= 18 && h < 23) return 2;
        return 3;
    }

    private static String slotLabel(LocalDateTime t) {
        return SLOT_LABELS[slotIndex(t)];
    }

    /** 场景特征：时段、周末、时长档、是否包段 */
    private static double[] contextVec(LocalDateTime t, int minutes, boolean usePackage,
                                       int dim, int offSlot, int offWeekend, int offDur, int offPkg) {
        double[] v = new double[dim];
        v[offSlot + slotIndex(t)] = 1.0;
        if (t != null) {
            int dow = t.getDayOfWeek().getValue();
            if (dow == 6 || dow == 7) v[offWeekend] = 0.9;
        }
        int durIdx = minutes <= 120 ? 0 : (minutes <= 180 ? 1 : 2);
        v[offDur + durIdx] = 0.8;
        if (usePackage) v[offPkg] = 0.7;
        normalize(v);
        return v;
    }

    private static double priceLevel(BigDecimal p, BigDecimal minP, BigDecimal maxP) {
        if (p == null || minP == null || maxP == null || maxP.compareTo(minP) <= 0) return 0.5;
        return p.subtract(minP).divide(maxP.subtract(minP), 4, RoundingMode.HALF_UP).doubleValue();
    }

    private static void addScaled(double[] dst, double[] src, double k) {
        if (src == null || k == 0) return;
        for (int i = 0; i < dst.length && i < src.length; i++) dst[i] += src[i] * k;
    }

    private static void normalize(double[] v) {
        double s = 0;
        for (double x : v) s += x * x;
        if (s <= 1e-12) return;
        double inv = 1.0 / Math.sqrt(s);
        for (int i = 0; i < v.length; i++) v[i] *= inv;
    }

    private static double dot(double[] a, double[] b) {
        double s = 0;
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) s += a[i] * b[i];
        return s;
    }

    /** 数值稳定的带温度 softmax */
    private static double[] softmax(double[] energy, double temperature) {
        int n = energy.length;
        double[] out = new double[n];
        if (n == 0) return out;
        double t = temperature <= 0 ? 1.0 : temperature;
        double max = Double.NEGATIVE_INFINITY;
        for (double e : energy) if (e > max) max = e;
        double sum = 0;
        for (int i = 0; i < n; i++) {
            out[i] = Math.exp((energy[i] - max) / t);
            sum += out[i];
        }
        if (sum <= 0 || Double.isNaN(sum)) {
            Arrays.fill(out, 1.0 / n);
            return out;
        }
        for (int i = 0; i < n; i++) out[i] /= sum;
        return out;
    }

    private static double round(double v, int scale) {
        double p = Math.pow(10, scale);
        return Math.round(v * p) / p;
    }
}
