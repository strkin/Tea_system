package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.Dates;
import com.tearoom.common.LoginUser;
import com.tearoom.common.Params;
import com.tearoom.entity.Member;
import com.tearoom.entity.Room;
import com.tearoom.entity.TeaItem;
import com.tearoom.entity.TeaOrder;
import com.tearoom.entity.TeaStockLog;
import com.tearoom.entity.UsageSession;
import com.tearoom.mapper.MemberMapper;
import com.tearoom.mapper.RoomMapper;
import com.tearoom.mapper.TeaItemMapper;
import com.tearoom.mapper.TeaOrderMapper;
import com.tearoom.mapper.TeaStockLogMapper;
import com.tearoom.mapper.UsageSessionMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 自助选茶 / 店内茶品库存。
 *
 *  - 店内茶品（t_tea_item）维护店内自营茶叶库存（克）、每份克数与每份价格，顾客端实时可见存量与可售份数；
 *  - 顾客自助下单（t_tea_order）按份扣减库存：先校验并原子扣减库存（库存不足不允许下单），支持余额支付 / 在线支付（演示模拟）；
 *  - 每次库存变化写入 t_tea_stock_log（入库、售出、盘点、取消退回），店长/店员可查流水；
 *  - 若顾客当前有在用包厢（计时中/临时离场），订单自动关联该包厢显示“送至包厢”，否则为“到店自取”；
 *  - 店员出茶（待出茶→已出茶）、顾客或店员取消待出茶订单（取消退回库存，余额支付原路退回储值本金）。
 */
@Service
@RequiredArgsConstructor
public class StoreTeaService {
    private final TeaItemMapper itemMapper;
    private final TeaOrderMapper orderMapper;
    private final TeaStockLogMapper stockLogMapper;
    private final MemberMapper memberMapper;
    private final UsageSessionMapper sessionMapper;
    private final RoomMapper roomMapper;
    private final WalletService walletService;
    private final NotificationService notificationService;
    private final OperationLogService operationLogService;

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final int LOW_STOCK_SERVINGS = 6;
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    // ==================== 店内茶品与库存 ====================

    /** 茶品列表：顾客只看上架茶品；员工可见全部（含下架） */
    public List<Map<String, Object>> items(LoginUser user) {
        LambdaQueryWrapper<TeaItem> w = new LambdaQueryWrapper<TeaItem>()
                .orderByAsc(TeaItem::getSortNo).orderByAsc(TeaItem::getId);
        if (user != null && user.isCustomer()) w.eq(TeaItem::getStatus, 1);
        List<Map<String, Object>> res = new ArrayList<>();
        for (TeaItem it : itemMapper.selectList(w)) res.add(itemView(it));
        return res;
    }

    private Map<String, Object> itemView(TeaItem it) {
        BigDecimal stock = nz(it.getStockGrams());
        BigDecimal serving = nz(it.getServingGrams());
        int servings = serving.compareTo(ZERO) > 0 ? stock.divide(serving, 0, RoundingMode.DOWN).intValue() : 0;
        String stockStatus = servings <= 0 ? "SOLD_OUT" : (servings <= LOW_STOCK_SERVINGS ? "LOW" : "ENOUGH");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", it.getId());
        m.put("teaCode", it.getTeaCode());
        m.put("teaName", it.getTeaName());
        m.put("category", it.getCategory());
        m.put("price", it.getPrice());
        m.put("servingGrams", it.getServingGrams());
        m.put("stockGrams", it.getStockGrams());
        m.put("description", it.getDescription());
        m.put("status", it.getStatus());
        m.put("sortNo", it.getSortNo());
        m.put("servings", servings);
        m.put("stockStatus", stockStatus);
        m.put("lowStock", servings > 0 && servings <= LOW_STOCK_SERVINGS);
        m.put("createdAt", it.getCreatedAt());
        m.put("updatedAt", it.getUpdatedAt());
        return m;
    }

    @Transactional
    public Map<String, Object> addItem(Map<String, Object> body, LoginUser user) {
        requireStaff(user, "仅员工可维护店内茶品");
        String name = str(body.get("teaName"));
        String category = str(body.get("category"));
        if (name == null || name.isBlank()) throw new BizException("请填写茶品名称");
        if (name.trim().length() > 50) throw new BizException("茶品名称不能超过 50 个字");
        if (category == null || category.isBlank()) throw new BizException("请填写茶品品类");
        if (category.trim().length() > 20) throw new BizException("品类不能超过 20 个字");
        name = name.trim();
        category = category.trim();
        BigDecimal price = Params.toDec(body.get("price"));
        if (price == null || price.compareTo(ZERO) <= 0 || price.compareTo(new BigDecimal("9999")) > 0)
            throw new BizException("每份价格需在 0.01 ~ 9999 元之间");
        BigDecimal serving = Params.toDec(body.get("servingGrams"));
        if (serving == null) serving = new BigDecimal("8");
        if (serving.compareTo(ZERO) <= 0 || serving.compareTo(new BigDecimal("100")) > 0)
            throw new BizException("每份克数需在 0.01 ~ 100 克之间");
        BigDecimal stock = Params.toDec(body.get("stockGrams"));
        if (stock == null) stock = ZERO;
        if (stock.compareTo(ZERO) < 0 || stock.compareTo(new BigDecimal("50000")) > 0)
            throw new BizException("初始库存需在 0 ~ 50000 克之间");
        Long dup = itemMapper.selectCount(new LambdaQueryWrapper<TeaItem>().eq(TeaItem::getTeaName, name));
        if (dup != null && dup > 0) throw new BizException("已存在同名茶品「" + name + "」");
        String desc = str(body.get("description"));
        if (desc != null && desc.length() > 200) desc = desc.substring(0, 200);
        Integer sort = Params.toInt(body.get("sortNo"));

        TeaItem it = new TeaItem();
        it.setTeaCode(generateCode());
        it.setTeaName(name);
        it.setCategory(category);
        it.setPrice(price.setScale(2, RoundingMode.HALF_UP));
        it.setServingGrams(serving.setScale(2, RoundingMode.HALF_UP));
        it.setStockGrams(stock.setScale(2, RoundingMode.HALF_UP));
        it.setDescription(desc == null ? "" : desc.trim());
        it.setStatus(1);
        it.setSortNo(sort == null ? 99 : sort);
        LocalDateTime now = LocalDateTime.now();
        it.setCreatedAt(now);
        it.setUpdatedAt(now);
        itemMapper.insert(it);
        if (stock.compareTo(ZERO) > 0) {
            writeStockLog(it.getId(), 1, stock, ZERO, stock, user, "新增茶品初始入库");
        }
        operationLogService.log(user, "STORE_TEA_ADD", "TEA_ITEM", it.getId(),
                "新增店内茶品「" + name + "」（" + category + "），￥" + it.getPrice() + "/份（" + it.getServingGrams() + " 克/份），初始库存 " + it.getStockGrams() + " 克");
        return itemView(itemMapper.selectById(it.getId()));
    }

    @Transactional
    public Map<String, Object> updateItem(Long id, Map<String, Object> body, LoginUser user) {
        requireStaff(user, "仅员工可维护店内茶品");
        TeaItem it = requireItem(id);
        String name = str(body.get("teaName"));
        if (name != null && !name.isBlank()) {
            name = name.trim();
            if (name.length() > 50) throw new BizException("茶品名称不能超过 50 个字");
            Long dup = itemMapper.selectCount(new LambdaQueryWrapper<TeaItem>()
                    .eq(TeaItem::getTeaName, name).ne(TeaItem::getId, id));
            if (dup != null && dup > 0) throw new BizException("已存在同名茶品「" + name + "」");
            it.setTeaName(name);
        }
        String category = str(body.get("category"));
        if (category != null && !category.isBlank()) {
            if (category.trim().length() > 20) throw new BizException("品类不能超过 20 个字");
            it.setCategory(category.trim());
        }
        BigDecimal price = Params.toDec(body.get("price"));
        if (price != null) {
            if (price.compareTo(ZERO) <= 0 || price.compareTo(new BigDecimal("9999")) > 0)
                throw new BizException("每份价格需在 0.01 ~ 9999 元之间");
            it.setPrice(price.setScale(2, RoundingMode.HALF_UP));
        }
        BigDecimal serving = Params.toDec(body.get("servingGrams"));
        if (serving != null) {
            if (serving.compareTo(ZERO) <= 0 || serving.compareTo(new BigDecimal("100")) > 0)
                throw new BizException("每份克数需在 0.01 ~ 100 克之间");
            it.setServingGrams(serving.setScale(2, RoundingMode.HALF_UP));
        }
        if (body.containsKey("description")) {
            String desc = str(body.get("description"));
            it.setDescription(desc == null ? "" : (desc.length() > 200 ? desc.substring(0, 200) : desc.trim()));
        }
        if (body.containsKey("sortNo")) {
            Integer sort = Params.toInt(body.get("sortNo"));
            if (sort != null) it.setSortNo(sort);
        }
        if (body.containsKey("status")) {
            Integer st = Params.toInt(body.get("status"));
            if (st != null) it.setStatus(st == 1 ? 1 : 0);
        }
        it.setUpdatedAt(LocalDateTime.now());
        itemMapper.updateById(it);
        operationLogService.log(user, "STORE_TEA_EDIT", "TEA_ITEM", id,
                "编辑店内茶品「" + it.getTeaName() + "」：￥" + it.getPrice() + "/份（" + it.getServingGrams() + " 克/份），状态 " + (it.getStatus() == 1 ? "上架" : "下架"));
        return itemView(itemMapper.selectById(id));
    }

    /** 入库（增加库存） */
    @Transactional
    public Map<String, Object> stockIn(Long id, BigDecimal grams, String remark, LoginUser user) {
        requireStaff(user, "仅员工可办理入库");
        if (grams == null || grams.compareTo(ZERO) <= 0) throw new BizException("入库克数必须大于 0");
        if (grams.compareTo(new BigDecimal("50000")) > 0) throw new BizException("单次入库不能超过 50000 克");
        grams = grams.setScale(2, RoundingMode.HALF_UP);
        TeaItem it = requireItem(id);
        BigDecimal before = nz(it.getStockGrams());
        itemMapper.addStock(id, grams);
        BigDecimal after = before.add(grams);
        writeStockLog(id, 1, grams, before, after, user, isBlank(remark) ? "采购入库" : remark.trim());
        operationLogService.log(user, "STORE_TEA_STOCK_IN", "TEA_ITEM", id,
                "店内茶品「" + it.getTeaName() + "」入库 " + grams + " 克：" + before + " → " + after + " 克");
        return itemView(itemMapper.selectById(id));
    }

    /** 盘点：以实盘克数为准调整库存并记录差异 */
    @Transactional
    public Map<String, Object> inventory(Long id, BigDecimal actualGrams, String remark, LoginUser user) {
        requireStaff(user, "仅员工可盘点库存");
        if (actualGrams == null || actualGrams.compareTo(ZERO) < 0) throw new BizException("请填写正确的实盘克数");
        if (actualGrams.compareTo(new BigDecimal("50000")) > 0) throw new BizException("实盘克数不能超过 50000 克");
        actualGrams = actualGrams.setScale(2, RoundingMode.HALF_UP);
        TeaItem it = requireItem(id);
        BigDecimal before = nz(it.getStockGrams());
        BigDecimal diff = actualGrams.subtract(before);
        if (diff.compareTo(ZERO) != 0) {
            it.setStockGrams(actualGrams);
            it.setUpdatedAt(LocalDateTime.now());
            itemMapper.updateById(it);
            String r = isBlank(remark) ? "库存盘点调整" : remark.trim();
            writeStockLog(id, 4, diff, before, actualGrams, user, r);
            operationLogService.log(user, "STORE_TEA_INVENTORY", "TEA_ITEM", id,
                    "店内茶品「" + it.getTeaName() + "」盘点：" + before + " → " + actualGrams + " 克（差异 " + (diff.signum() > 0 ? "+" : "") + diff + " 克）");
        }
        return itemView(itemMapper.selectById(id));
    }

    /** 库存流水 */
    public List<TeaStockLog> stockLogs(Long id, LoginUser user) {
        requireStaff(user, "仅员工可查看库存流水");
        requireItem(id);
        return stockLogMapper.selectList(new LambdaQueryWrapper<TeaStockLog>()
                .eq(TeaStockLog::getItemId, id).orderByDesc(TeaStockLog::getId).last("limit 100"));
    }

    /** 报损（扣减库存，仅员工；作为盘点/入库之外的异常损耗记录） */
    @Transactional
    public Map<String, Object> loss(Long id, BigDecimal grams, String remark, LoginUser user) {
        requireStaff(user, "仅员工可登记报损");
        if (grams == null || grams.compareTo(ZERO) <= 0) throw new BizException("报损克数必须大于 0");
        grams = grams.setScale(2, RoundingMode.HALF_UP);
        TeaItem it = requireItem(id);
        BigDecimal before = nz(it.getStockGrams());
        if (grams.compareTo(before) > 0) throw new BizException("报损克数不能超过当前库存 " + before + " 克");
        itemMapper.deductStock(id, grams);
        BigDecimal after = before.subtract(grams);
        writeStockLog(id, 3, grams.negate(), before, after, user, isBlank(remark) ? "茶叶报损" : remark.trim());
        operationLogService.log(user, "STORE_TEA_LOSS", "TEA_ITEM", id,
                "店内茶品「" + it.getTeaName() + "」报损 " + grams + " 克：" + before + " → " + after + " 克");
        return itemView(itemMapper.selectById(id));
    }

    // ==================== 自助选茶订单 ====================

    @Transactional
    public Map<String, Object> placeOrder(LoginUser user, Map<String, Object> body) {
        if (!user.isCustomer() || user.memberId() == null) throw new BizException(403, "仅顾客可自助选茶");
        Long memberId = user.memberId();
        Member member = memberMapper.selectById(memberId);
        if (member == null) throw new BizException("会员不存在");
        Long itemId = Params.toLong(body.get("itemId"));
        if (itemId == null) throw new BizException("请选择茶品");
        Integer qty = Params.toInt(body.get("qty"));
        if (qty == null) qty = 1;
        if (qty < 1 || qty > 10) throw new BizException("每次可选 1 ~ 10 份");
        String payMethod = body.get("payMethod") == null ? "WALLET" : String.valueOf(body.get("payMethod")).trim().toUpperCase();
        boolean wallet = !"ONLINE".equals(payMethod);
        String remark = str(body.get("remark"));
        if (remark != null && remark.length() > 100) remark = remark.substring(0, 100);

        TeaItem item = itemMapper.selectById(itemId);
        if (item == null || item.getStatus() == null || item.getStatus() != 1)
            throw new BizException("茶品不存在或已下架");
        BigDecimal serving = nz(item.getServingGrams());
        BigDecimal grams = serving.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
        if (grams.compareTo(ZERO) <= 0) throw new BizException("茶品规格异常，无法下单");

        // 原子扣减库存，防止并发超卖
        int updated = itemMapper.deductStock(itemId, grams);
        if (updated == 0) {
            TeaItem latest = itemMapper.selectById(itemId);
            BigDecimal left = nz(latest.getStockGrams());
            int leftServings = serving.compareTo(ZERO) > 0 ? left.divide(serving, 0, RoundingMode.DOWN).intValue() : 0;
            throw new BizException("库存不足：当前店内仅剩 " + left + " 克（约 " + leftServings + " 份），无法选择 " + qty + " 份");
        }
        TeaItem afterItem = itemMapper.selectById(itemId);
        BigDecimal after = nz(afterItem.getStockGrams());
        BigDecimal before = after.add(grams);
        BigDecimal total = nz(item.getPrice()).multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);

        if (wallet) {
            walletService.deduct(memberId, total, null, null, null, "自助选茶：" + item.getTeaName() + " ×" + qty);
        }

        // 若顾客当前有在用包厢，自动关联并送茶到包厢；否则到店自取
        Long sessionId = null;
        String roomName = null;
        UsageSession active = sessionMapper.selectOne(new LambdaQueryWrapper<UsageSession>()
                .eq(UsageSession::getMemberId, memberId).in(UsageSession::getStatus, 1, 2)
                .orderByDesc(UsageSession::getId).last("limit 1"));
        if (active != null) {
            sessionId = active.getId();
            Room room = roomMapper.selectById(active.getRoomId());
            roomName = room == null ? null : room.getRoomName();
        }

        TeaOrder o = new TeaOrder();
        o.setOrderNo("TO" + System.currentTimeMillis() + ThreadLocalRandom.current().nextInt(100, 999));
        o.setMemberId(memberId);
        o.setItemId(itemId);
        o.setItemName(item.getTeaName());
        o.setQty(qty);
        o.setServingGrams(serving);
        o.setGrams(grams);
        o.setUnitPrice(item.getPrice());
        o.setTotalAmount(total);
        o.setPayMethod(wallet ? 2 : 1);
        o.setStatus(1);
        o.setSessionId(sessionId);
        o.setRoomName(roomName);
        o.setRemark(remark);
        LocalDateTime now = LocalDateTime.now();
        o.setCreatedAt(now);
        o.setUpdatedAt(now);
        orderMapper.insert(o);

        writeStockLog(itemId, 2, grams.negate(), before, after, user,
                "自助选茶订单 " + o.getOrderNo() + "（" + qty + " 份）");

        String place = roomName != null ? "，已关联您在用的「" + roomName + "」，店员出茶后送至包厢" : "，请到前台自取/由店员现场冲泡";
        notificationService.notifyMember(memberId, "TEA_ORDER", "自助选茶成功",
                "您已选择「" + item.getTeaName() + "」×" + qty + " 份（" + grams + " 克），实付 ￥" + total
                        + "（" + (wallet ? "余额支付" : "在线支付") + "）" + place + "。", null, "STORE_TEA", o.getId());
        notificationService.notifyStaff("TEA_ORDER", "新自助选茶订单",
                "会员 " + member.getNickname() + " 选择了「" + item.getTeaName() + "」×" + qty + " 份，实付 ￥" + total
                        + (roomName != null ? "，送至包厢「" + roomName + "」" : "，到店自取") + "，请及时出茶。", null, "STORE_TEA", o.getId());
        operationLogService.log(user, "STORE_TEA_ORDER", "TEA_ORDER", o.getId(),
                "会员 " + member.getNickname() + " 自助选茶「" + item.getTeaName() + "」×" + qty + " 份（" + grams + " 克），实付 ￥" + total + "，" + (wallet ? "余额支付" : "在线支付"));
        return orderView(orderMapper.selectById(o.getId()));
    }

    /** 订单列表：顾客返回本人订单；员工返回全部订单 */
    public List<Map<String, Object>> orders(LoginUser user) {
        LambdaQueryWrapper<TeaOrder> w = new LambdaQueryWrapper<TeaOrder>().orderByDesc(TeaOrder::getId);
        if (user.isCustomer()) {
            if (user.memberId() == null) return new ArrayList<>();
            w.eq(TeaOrder::getMemberId, user.memberId());
        }
        List<Map<String, Object>> res = new ArrayList<>();
        Map<Long, Member> cache = new HashMap<>();
        for (TeaOrder o : orderMapper.selectList(w)) res.add(orderView(o, cache));
        return res;
    }

    /** 出茶（待出茶 → 已出茶） */
    @Transactional
    public Map<String, Object> serve(Long id, LoginUser user) {
        requireStaff(user, "仅员工可操作出茶");
        TeaOrder o = requireOrder(id);
        if (o.getStatus() == null || o.getStatus() != 1) throw new BizException("当前订单状态不允许出茶");
        o.setStatus(2);
        o.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(o);
        notificationService.notifyMember(o.getMemberId(), "TEA_SERVED", "选茶订单已出茶",
                "您的「" + o.getItemName() + "」×" + o.getQty() + " 份（" + o.getGrams() + " 克）已备好"
                        + (o.getRoomName() != null ? "，已送至包厢「" + o.getRoomName() + "」" : "，请到前台取茶") + "。",
                null, "STORE_TEA", o.getId());
        operationLogService.log(user, "STORE_TEA_SERVE", "TEA_ORDER", id,
                "选茶订单 " + o.getOrderNo() + " 出茶：「" + o.getItemName() + "」×" + o.getQty() + " 份");
        return orderView(orderMapper.selectById(id));
    }

    /** 取消待出茶订单：退回库存；余额支付退回储值本金，在线支付演示原路退回 */
    @Transactional
    public Map<String, Object> cancel(Long id, String reason, LoginUser user) {
        TeaOrder o = requireOrder(id);
        if (user.isCustomer() && !Objects.equals(o.getMemberId(), user.memberId()))
            throw new BizException(403, "无权操作他人订单");
        if (o.getStatus() == null || o.getStatus() != 1) throw new BizException("仅待出茶订单可以取消");
        o.setStatus(3);
        o.setUpdatedAt(LocalDateTime.now());
        orderMapper.updateById(o);

        // 退回库存
        TeaItem it = itemMapper.selectById(o.getItemId());
        if (it != null) {
            BigDecimal before = nz(it.getStockGrams());
            itemMapper.addStock(o.getItemId(), o.getGrams());
            BigDecimal after = before.add(o.getGrams());
            writeStockLog(o.getItemId(), 5, o.getGrams(), before, after, user,
                    "取消选茶订单 " + o.getOrderNo() + " 退回库存（" + o.getQty() + " 份）");
        }
        boolean wallet = o.getPayMethod() != null && o.getPayMethod() == 2;
        if (wallet) {
            walletService.refund(o.getMemberId(), o.getTotalAmount(), null, "选茶订单取消退款：" + o.getOrderNo());
        }
        String refundText = wallet ? "，￥" + o.getTotalAmount() + " 已退回储值本金" : "，在线支付 ￥" + o.getTotalAmount() + " 将原路退回（演示）";
        notificationService.notifyMember(o.getMemberId(), "TEA_ORDER_CANCEL", "选茶订单已取消",
                "您的「" + o.getItemName() + "」×" + o.getQty() + " 份订单已取消" + refundText + "。", null, "STORE_TEA", o.getId());
        Member m = memberMapper.selectById(o.getMemberId());
        operationLogService.log(user, "STORE_TEA_CANCEL", "TEA_ORDER", id,
                "取消选茶订单 " + o.getOrderNo() + "（会员 " + (m == null ? o.getMemberId() : m.getNickname()) + "，「" + o.getItemName() + "」×" + o.getQty() + " 份）"
                        + (isBlank(reason) ? "" : "，原因：" + reason.trim()) + "，库存已退回");
        return orderView(orderMapper.selectById(id));
    }

    // ==================== 内部工具 ====================

    private Map<String, Object> orderView(TeaOrder o) {
        return orderView(o, new HashMap<>());
    }

    private Map<String, Object> orderView(TeaOrder o, Map<Long, Member> cache) {
        Member m = cache.computeIfAbsent(o.getMemberId(), id -> memberMapper.selectById(id));
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", o.getId());
        map.put("orderNo", o.getOrderNo());
        map.put("memberId", o.getMemberId());
        map.put("memberName", m == null ? null : m.getNickname());
        map.put("memberPhone", m == null ? null : m.getPhone());
        map.put("itemId", o.getItemId());
        map.put("itemName", o.getItemName());
        map.put("qty", o.getQty());
        map.put("servingGrams", o.getServingGrams());
        map.put("grams", o.getGrams());
        map.put("unitPrice", o.getUnitPrice());
        map.put("totalAmount", o.getTotalAmount());
        map.put("payMethod", o.getPayMethod());
        map.put("status", o.getStatus());
        map.put("sessionId", o.getSessionId());
        map.put("roomName", o.getRoomName());
        map.put("remark", o.getRemark());
        map.put("createdAt", o.getCreatedAt());
        map.put("updatedAt", o.getUpdatedAt());
        return map;
    }

    private void writeStockLog(Long itemId, int changeType, BigDecimal change, BigDecimal before, BigDecimal after,
                               LoginUser user, String remark) {
        TeaStockLog l = new TeaStockLog();
        l.setItemId(itemId);
        l.setChangeType(changeType);
        l.setChangeGrams(change.setScale(2, RoundingMode.HALF_UP));
        l.setBeforeGrams(before.setScale(2, RoundingMode.HALF_UP));
        l.setAfterGrams(after.setScale(2, RoundingMode.HALF_UP));
        boolean customer = user != null && user.isCustomer();
        l.setOperatorType(customer ? "MEMBER" : "STAFF");
        l.setOperatorId(user == null ? null : (customer ? user.memberId() : user.id()));
        l.setOperatorName(user == null ? null : user.name());
        l.setRemark(remark != null && remark.length() > 250 ? remark.substring(0, 250) : remark);
        l.setCreatedAt(LocalDateTime.now());
        stockLogMapper.insert(l);
    }

    private TeaItem requireItem(Long id) {
        if (id == null) throw new BizException("请选择茶品");
        TeaItem it = itemMapper.selectById(id);
        if (it == null) throw new BizException("茶品不存在");
        return it;
    }

    private TeaOrder requireOrder(Long id) {
        if (id == null) throw new BizException("请选择选茶订单");
        TeaOrder o = orderMapper.selectById(id);
        if (o == null) throw new BizException("选茶订单不存在");
        return o;
    }

    private void requireStaff(LoginUser user, String message) {
        if (user == null || user.isCustomer()) throw new BizException(403, message);
    }

    private String generateCode() {
        long n = itemMapper.selectCount(null) + 1;
        while (true) {
            String c = String.format("T%03d", n);
            Long cnt = itemMapper.selectCount(new LambdaQueryWrapper<TeaItem>().eq(TeaItem::getTeaCode, c));
            if (cnt == null || cnt == 0) return c;
            n++;
        }
    }

    private static BigDecimal nz(BigDecimal v) { return v == null ? ZERO : v; }

    private static String str(Object o) { return o == null ? null : String.valueOf(o); }

    private static boolean isBlank(String s) { return s == null || s.trim().isEmpty(); }
}
