package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.common.Params;
import com.tearoom.config.WechatProperties;
import com.tearoom.entity.Booking;
import com.tearoom.entity.MemberOpenid;
import com.tearoom.entity.PaymentOrder;
import com.tearoom.entity.PaymentRefund;
import com.tearoom.mapper.BookingMapper;
import com.tearoom.mapper.MemberOpenidMapper;
import com.tearoom.mapper.PaymentOrderMapper;
import com.tearoom.mapper.PaymentRefundMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 统一支付服务：
 * - 接入模式：微信支付 APIv3（配置齐备时自动启用）/ 本地模拟（未配置且 mock-enabled=true）
 * - 业务类型：BOOKING 订厢支付、RECHARGE 储值充值
 * - 支持 JSAPI（小程序）与 NATIVE（扫码）渠道
 * - 支付成功由回调、主动查单、模拟支付统一调用 PaymentSuccessService 幂等履约
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final Set<String> CHANNELS = Set.of("JSAPI", "NATIVE");

    private final PaymentOrderMapper orderMapper;
    private final PaymentRefundMapper refundMapper;
    private final MemberOpenidMapper openidMapper;
    private final BookingMapper bookingMapper;
    private final WechatProperties props;
    private final WechatPayClient payClient;
    private final PaymentSuccessService successService;

    // ==================== 配置 ====================

    public Map<String, Object> config() {
        boolean realPay = props.payConfigured();
        boolean realLogin = props.loginConfigured();
        Map<String, Object> res = new LinkedHashMap<>();
        String payMode = realPay ? "WECHAT" : (props.isMockEnabled() ? "MOCK" : "UNCONFIGURED");
        String loginMode = realLogin ? "WECHAT" : (props.isMockEnabled() ? "MOCK" : "UNCONFIGURED");
        res.put("mode", payMode);
        res.put("mock", "MOCK".equals(payMode));
        res.put("payMode", payMode);
        res.put("loginMode", loginMode);
        res.put("appId", props.getAppId() == null || props.getAppId().isBlank() ? null : props.getAppId());
        res.put("channels", List.of("JSAPI", "NATIVE"));
        res.put("currency", "CNY");
        res.put("notifyConfigured", realPay);
        return res;
    }

    // ==================== 创建支付单 ====================

    public Map<String, Object> createOrder(LoginUser user, Map<String, Object> body) {
        if (!user.isCustomer() || user.memberId() == null) throw new BizException(403, "仅顾客可发起支付");
        if (body == null) body = new LinkedHashMap<>();
        String bizType = trim(body.get("bizType"));
        if (bizType == null) throw new BizException("请指定支付业务类型");
        bizType = bizType.toUpperCase();
        String channel = trim(body.get("channel"));
        channel = channel == null ? "JSAPI" : channel.toUpperCase();
        if (!CHANNELS.contains(channel)) throw new BizException("不支持的支付渠道：" + channel);
        Long bizId = Params.toLong(body.get("bizId"));
        BigDecimal amount;
        String description;
        if ("BOOKING".equals(bizType)) {
            if (bizId == null) throw new BizException("缺少订厢单参数");
            Booking b = bookingMapper.selectById(bizId);
            if (b == null) throw new BizException("订厢单不存在");
            if (!Objects.equals(b.getMemberId(), user.memberId())) throw new BizException(403, "无权支付他人订单");
            if (b.getStatus() == null || b.getStatus() != 0) throw new BizException("当前订单状态不允许支付");
            BigDecimal total = b.getTotalAmount() == null ? ZERO : b.getTotalAmount();
            BigDecimal paid = b.getPaidAmount() == null ? ZERO : b.getPaidAmount();
            amount = total.subtract(paid).setScale(2, RoundingMode.HALF_UP);
            if (amount.compareTo(ZERO) <= 0) throw new BizException("订单无需支付");
            description = "共享茶室订厢-" + b.getBookingNo();
        } else if ("RECHARGE".equals(bizType)) {
            amount = validateRechargeAmount(Params.toDec(body.get("amount")));
            bizId = null;
            description = "共享茶室储值充值";
        } else {
            throw new BizException("不支持的支付业务类型：" + bizType);
        }

        boolean realPay = props.payConfigured();
        if (!realPay && !props.isMockEnabled()) throw new BizException("微信支付未配置，请设置商户参数或开启模拟支付");

        String openid = null;
        if (realPay && "JSAPI".equals(channel)) {
            MemberOpenid bind = openidMapper.selectOne(new LambdaQueryWrapper<MemberOpenid>()
                    .eq(MemberOpenid::getMemberId, user.memberId()).last("limit 1"));
            if (bind == null || bind.getOpenid() == null || bind.getOpenid().isBlank()) {
                throw new BizException("请先使用微信一键登录绑定会员后再支付");
            }
            openid = bind.getOpenid();
        }

        // 复用短时间内的同业务待支付单，避免重复下单
        PaymentOrder existing = findPending(user.memberId(), bizType, bizId, channel, amount);
        if (existing != null) {
            boolean usable;
            if (!realPay) {
                usable = true;
            } else {
                boolean hasPrepay = "JSAPI".equals(channel)
                        ? existing.getPrepayId() != null && !existing.getPrepayId().isBlank()
                        : existing.getCodeUrl() != null && !existing.getCodeUrl().isBlank();
                usable = hasPrepay && existing.getCreatedAt() != null
                        && existing.getCreatedAt().isAfter(LocalDateTime.now().minusMinutes(110));
            }
            if (usable) return view(existing);
            markClosed(existing);
        }

        LocalDateTime now = LocalDateTime.now();
        PaymentOrder o = new PaymentOrder();
        o.setPayNo("P" + DateTimeFormatter.ofPattern("yyyyMMddHHmmss").format(now)
                + String.format("%06d", ThreadLocalRandom.current().nextInt(1000000)));
        o.setBizType(bizType);
        o.setBizId(bizId);
        o.setMemberId(user.memberId());
        o.setAmount(amount.setScale(2, RoundingMode.HALF_UP));
        o.setChannel(channel);
        o.setStatus("PENDING");
        o.setCreatedAt(now);
        o.setUpdatedAt(now);
        orderMapper.insert(o);

        if (realPay) {
            try {
                if ("JSAPI".equals(channel)) {
                    Map<String, Object> resp = payClient.createJsapi(o.getPayNo(), description, fen(o.getAmount()), openid);
                    String prepayId = trim(resp.get("prepay_id"));
                    if (prepayId == null) throw new BizException("微信下单未返回 prepay_id");
                    o.setPrepayId(prepayId);
                } else {
                    Map<String, Object> resp = payClient.createNative(o.getPayNo(), description, fen(o.getAmount()));
                    String codeUrl = trim(resp.get("code_url"));
                    if (codeUrl == null) throw new BizException("微信下单未返回 code_url");
                    o.setCodeUrl(codeUrl);
                }
                o.setUpdatedAt(LocalDateTime.now());
                orderMapper.updateById(o);
            } catch (RuntimeException e) {
                o.setStatus("FAILED");
                o.setUpdatedAt(LocalDateTime.now());
                orderMapper.updateById(o);
                if (e instanceof BizException be) throw be;
                throw new BizException("微信支付下单失败：" + e.getMessage());
            }
        }
        return view(o);
    }

    private PaymentOrder findPending(Long memberId, String bizType, Long bizId, String channel, BigDecimal amount) {
        LambdaQueryWrapper<PaymentOrder> w = new LambdaQueryWrapper<PaymentOrder>()
                .eq(PaymentOrder::getMemberId, memberId)
                .eq(PaymentOrder::getBizType, bizType)
                .eq(PaymentOrder::getChannel, channel)
                .eq(PaymentOrder::getAmount, amount)
                .eq(PaymentOrder::getStatus, "PENDING");
        if (bizId == null) w.isNull(PaymentOrder::getBizId);
        else w.eq(PaymentOrder::getBizId, bizId);
        w.orderByDesc(PaymentOrder::getId).last("limit 1");
        return orderMapper.selectOne(w);
    }

    // ==================== 查询 / 模拟支付 ====================

    public Map<String, Object> detail(LoginUser user, String payNo) {
        PaymentOrder o = requireOwned(user, payNo);
        if (props.payConfigured() && "PENDING".equals(o.getStatus())) {
            try {
                Map<String, Object> q = payClient.queryOrder(payNo);
                String tradeState = trim(q.get("trade_state"));
                if ("SUCCESS".equals(tradeState)) {
                    Map<String, Object> amt = asMap(q.get("amount"));
                    long totalFen = asLong(amt == null ? null : amt.get("total"), fen(o.getAmount()));
                    String txId = trim(q.get("transaction_id"));
                    Map<String, Object> payer = asMap(q.get("payer"));
                    String openid = payer == null ? null : trim(payer.get("openid"));
                    LocalDateTime paidAt = parseTime(trim(q.get("success_time")));
                    PaymentOrder done = successService.complete(payNo, txId, fenToYuan(totalFen), openid, paidAt);
                    return view(done);
                } else if ("CLOSED".equals(tradeState) || "REVOKED".equals(tradeState) || "PAYERROR".equals(tradeState)) {
                    LocalDateTime now = LocalDateTime.now();
                    orderMapper.update(null, new LambdaUpdateWrapper<PaymentOrder>()
                            .eq(PaymentOrder::getId, o.getId()).eq(PaymentOrder::getStatus, "PENDING")
                            .set(PaymentOrder::getStatus, "CLOSED")
                            .set(PaymentOrder::getClosedAt, now)
                            .set(PaymentOrder::getUpdatedAt, now));
                    o = orderMapper.selectById(o.getId());
                }
            } catch (BizException e) {
                log.warn("查询微信支付单 {} 状态失败：{}", payNo, e.getMessage());
            }
        }
        return view(o);
    }

    public Map<String, Object> mockPay(LoginUser user, String payNo) {
        if (props.payConfigured() || !props.isMockEnabled()) {
            throw new BizException(403, "当前为微信支付正式模式，不支持模拟支付");
        }
        if (!user.isCustomer() || user.memberId() == null) throw new BizException(403, "仅顾客可支付");
        PaymentOrder o = requireOwned(user, payNo);
        if ("SUCCESS".equals(o.getStatus()) || "REFUNDED".equals(o.getStatus())) return view(o);
        if (!"PENDING".equals(o.getStatus())) throw new BizException("支付单状态不允许支付：" + o.getStatus());
        PaymentOrder done = successService.complete(payNo, "MOCK" + System.currentTimeMillis(),
                o.getAmount(), null, LocalDateTime.now());
        return view(done);
    }

    // ==================== 退款 ====================

    /** 店长对已支付订单发起退款（框架级退款接口） */
    public Map<String, Object> refund(LoginUser user, String payNo, Map<String, Object> body) {
        if (!user.isManager()) throw new BizException(403, "仅店长可操作退款");
        PaymentOrder o = requireOrder(payNo);
        if (!"SUCCESS".equals(o.getStatus()) && !"REFUNDED".equals(o.getStatus())) {
            throw new BizException("当前支付单状态不允许退款");
        }
        if (body == null) body = new LinkedHashMap<>();
        BigDecimal paid = o.getPaidAmount() != null ? o.getPaidAmount() : o.getAmount();
        BigDecimal available = paid.subtract(refundedOrProcessingSum(payNo)).setScale(2, RoundingMode.HALF_UP);
        BigDecimal amount;
        if (body.get("amount") == null || String.valueOf(body.get("amount")).isBlank()) {
            amount = available;
        } else {
            amount = Params.toDec(body.get("amount"));
            if (amount == null) amount = available;
        }
        if (amount.compareTo(BigDecimal.ZERO) <= 0) throw new BizException("没有可退金额");
        if (amount.stripTrailingZeros().scale() > 2) throw new BizException("退款金额最多保留两位小数");
        amount = amount.setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(available) > 0) throw new BizException("退款金额超过可退金额（可退 ￥" + available + "）");
        String reason = trim(body.get("reason"));
        if (reason == null) reason = "店长退款";
        if (reason.length() > 80) reason = reason.substring(0, 80);

        PaymentRefund r = doRefund(o, amount, reason);
        PaymentOrder latest = orderMapper.selectById(o.getId());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("refundNo", r.getRefundNo());
        res.put("payNo", r.getPayNo());
        res.put("amount", r.getAmount());
        res.put("status", r.getStatus());
        res.put("refundId", r.getRefundId());
        res.put("reason", r.getReason());
        res.put("orderStatus", latest.getStatus());
        res.put("refundedAmount", sumRefund(latest.getPayNo(), "SUCCESS"));
        return res;
    }

    /**
     * 业务侧退款（取消订厢 / 改约退差）：对该业务已成功的支付单按可退金额依次退款。
     * 没有支付单（老网页端演示在线支付）时返回 0，保持原有仅记录退款金额的逻辑。
     */
    public BigDecimal refundForBiz(String bizType, Long bizId, BigDecimal amount, String reason) {
        if (amount == null || amount.compareTo(ZERO) <= 0) return ZERO;
        BigDecimal remaining = amount.setScale(2, RoundingMode.HALF_UP);
        BigDecimal refunded = ZERO;
        List<PaymentOrder> orders = orderMapper.selectList(new LambdaQueryWrapper<PaymentOrder>()
                .eq(PaymentOrder::getBizType, bizType).eq(PaymentOrder::getBizId, bizId)
                .in(PaymentOrder::getStatus, "SUCCESS", "REFUNDED").orderByDesc(PaymentOrder::getId));
        for (PaymentOrder o : orders) {
            if (remaining.compareTo(ZERO) <= 0) break;
            BigDecimal paid = o.getPaidAmount() != null ? o.getPaidAmount() : o.getAmount();
            BigDecimal avail = paid.subtract(refundedOrProcessingSum(o.getPayNo())).setScale(2, RoundingMode.HALF_UP);
            if (avail.compareTo(ZERO) <= 0) continue;
            BigDecimal part = remaining.min(avail);
            doRefund(o, part, reason == null ? "业务退款" : reason);
            refunded = refunded.add(part);
            remaining = remaining.subtract(part);
        }
        if (remaining.compareTo(ZERO) > 0) {
            log.warn("业务 {}#{} 退款 ￥{} 中，支付系统仅覆盖 ￥{}，差额按原有记录逻辑处理",
                    bizType, bizId, amount, refunded);
        }
        return refunded;
    }

    private PaymentRefund doRefund(PaymentOrder o, BigDecimal amount, String reason) {
        BigDecimal paid = o.getPaidAmount() != null ? o.getPaidAmount() : o.getAmount();
        BigDecimal available = paid.subtract(refundedOrProcessingSum(o.getPayNo())).setScale(2, RoundingMode.HALF_UP);
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) throw new BizException("退款金额必须大于 0");
        if (amount.compareTo(available) > 0) throw new BizException("退款金额超过可退金额（可退 ￥" + available + "）");
        LocalDateTime now = LocalDateTime.now();
        String refundNo = "R" + DateTimeFormatter.ofPattern("yyyyMMddHHmmss").format(now)
                + String.format("%06d", ThreadLocalRandom.current().nextInt(1000000));
        String refundId;
        String status;
        if (props.payConfigured()) {
            Map<String, Object> resp = payClient.refund(o.getPayNo(), refundNo, fen(paid), fen(amount), reason);
            refundId = trim(resp.get("refund_id"));
            String st = trim(resp.get("status"));
            if ("SUCCESS".equalsIgnoreCase(st)) status = "SUCCESS";
            else if ("CLOSED".equalsIgnoreCase(st) || "ABNORMAL".equalsIgnoreCase(st)) status = "FAILED";
            else status = "PROCESSING";
        } else if (props.isMockEnabled()) {
            refundId = "MOCK" + refundNo;
            status = "SUCCESS";
        } else {
            throw new BizException("支付系统未配置");
        }
        PaymentRefund r = new PaymentRefund();
        r.setRefundNo(refundNo);
        r.setPayNo(o.getPayNo());
        r.setAmount(amount.setScale(2, RoundingMode.HALF_UP));
        r.setStatus(status);
        r.setReason(reason);
        r.setRefundId(refundId);
        r.setCreatedAt(now);
        r.setUpdatedAt(now);
        refundMapper.insert(r);

        if (sumRefund(o.getPayNo(), "SUCCESS").compareTo(paid) >= 0) {
            orderMapper.update(null, new LambdaUpdateWrapper<PaymentOrder>()
                    .eq(PaymentOrder::getId, o.getId()).eq(PaymentOrder::getStatus, "SUCCESS")
                    .set(PaymentOrder::getStatus, "REFUNDED")
                    .set(PaymentOrder::getUpdatedAt, now));
        }
        return r;
    }

    // ==================== 关闭待支付单 ====================

    /** 订厢单取消 / 改约导致金额变化时，关闭旧的待支付单 */
    public void closePendingForBiz(String bizType, Long bizId) {
        List<PaymentOrder> pending = orderMapper.selectList(new LambdaQueryWrapper<PaymentOrder>()
                .eq(PaymentOrder::getBizType, bizType).eq(PaymentOrder::getBizId, bizId)
                .eq(PaymentOrder::getStatus, "PENDING"));
        for (PaymentOrder o : pending) {
            boolean canCloseLocal = true;
            if (props.payConfigured() && (o.getPrepayId() != null || o.getCodeUrl() != null)) {
                try {
                    payClient.closeOrder(o.getPayNo());
                } catch (Exception e) {
                    canCloseLocal = false;
                    log.warn("关闭微信支付单 {} 失败：{}", o.getPayNo(), e.getMessage());
                }
            }
            if (canCloseLocal) markClosed(o);
        }
    }

    private void markClosed(PaymentOrder o) {
        LocalDateTime now = LocalDateTime.now();
        orderMapper.update(null, new LambdaUpdateWrapper<PaymentOrder>()
                .eq(PaymentOrder::getId, o.getId()).eq(PaymentOrder::getStatus, "PENDING")
                .set(PaymentOrder::getStatus, "CLOSED")
                .set(PaymentOrder::getClosedAt, now)
                .set(PaymentOrder::getUpdatedAt, now));
    }

    // ==================== 微信回调 ====================

    public void handleWechatNotify(Map<String, String> headers, String body) {
        if (!props.payConfigured()) throw new BizException(503, "微信支付未配置");
        Map<String, Object> data = payClient.verifyAndDecryptNotify(headers, body);
        String tradeState = trim(data.get("trade_state"));
        if (!"SUCCESS".equals(tradeState)) return;
        String payNo = trim(data.get("out_trade_no"));
        if (payNo == null) throw new BizException("回调缺少商户订单号");
        PaymentOrder o = requireOrder(payNo);
        Map<String, Object> amt = asMap(data.get("amount"));
        long totalFen = asLong(amt == null ? null : amt.get("total"), fen(o.getAmount()));
        String txId = trim(data.get("transaction_id"));
        Map<String, Object> payer = asMap(data.get("payer"));
        String openid = payer == null ? null : trim(payer.get("openid"));
        LocalDateTime paidAt = parseTime(trim(data.get("success_time")));
        successService.complete(payNo, txId, fenToYuan(totalFen), openid, paidAt);
    }

    // ==================== 内部辅助 ====================

    private Map<String, Object> view(PaymentOrder o) {
        boolean realPay = props.payConfigured();
        boolean mock = !realPay && props.isMockEnabled();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("payNo", o.getPayNo());
        res.put("bizType", o.getBizType());
        res.put("bizId", o.getBizId());
        res.put("memberId", o.getMemberId());
        res.put("amount", o.getAmount());
        res.put("channel", o.getChannel());
        res.put("status", o.getStatus());
        res.put("mock", mock);
        res.put("mode", realPay ? "WECHAT" : (mock ? "MOCK" : "UNCONFIGURED"));
        res.put("transactionId", o.getTransactionId());
        res.put("paidAmount", o.getPaidAmount());
        res.put("paidAt", o.getPaidAt());
        res.put("createdAt", o.getCreatedAt());
        BigDecimal paid = o.getPaidAmount() != null ? o.getPaidAmount() : o.getAmount();
        BigDecimal refunded = sumRefund(o.getPayNo(), "SUCCESS");
        BigDecimal frozen = refundedOrProcessingSum(o.getPayNo());
        res.put("refundedAmount", refunded);
        res.put("refundableAmount", paid.subtract(frozen).max(ZERO));
        res.put("payParams", null);
        res.put("codeUrl", null);
        if (realPay && "PENDING".equals(o.getStatus())) {
            if ("JSAPI".equals(o.getChannel()) && o.getPrepayId() != null) {
                res.put("payParams", payClient.buildJsapiPayParams(o.getPrepayId()));
            } else if ("NATIVE".equals(o.getChannel()) && o.getCodeUrl() != null) {
                res.put("codeUrl", o.getCodeUrl());
            }
        }
        return res;
    }

    private PaymentOrder requireOrder(String payNo) {
        if (payNo == null || payNo.isBlank()) throw new BizException("缺少支付单号");
        PaymentOrder o = orderMapper.selectOne(new LambdaQueryWrapper<PaymentOrder>()
                .eq(PaymentOrder::getPayNo, payNo.trim()).last("limit 1"));
        if (o == null) throw new BizException("支付单不存在");
        return o;
    }

    private PaymentOrder requireOwned(LoginUser user, String payNo) {
        PaymentOrder o = requireOrder(payNo);
        if (user == null) throw new BizException(401, "未登录或登录已失效");
        if (user.isCustomer() && !Objects.equals(o.getMemberId(), user.memberId())) {
            throw new BizException(403, "无权查看该支付单");
        }
        return o;
    }

    private BigDecimal refundedOrProcessingSum(String payNo) {
        BigDecimal sum = sumRefund(payNo, "SUCCESS");
        BigDecimal processing = sumRefund(payNo, "PROCESSING");
        return sum.add(processing);
    }

    private BigDecimal sumRefund(String payNo, String status) {
        List<PaymentRefund> list = refundMapper.selectList(new LambdaQueryWrapper<PaymentRefund>()
                .eq(PaymentRefund::getPayNo, payNo).eq(PaymentRefund::getStatus, status));
        BigDecimal sum = ZERO;
        for (PaymentRefund r : list) {
            if (r.getAmount() != null) sum = sum.add(r.getAmount());
        }
        return sum.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal validateRechargeAmount(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) throw new BizException("请输入大于 0 的充值金额");
        if (amount.stripTrailingZeros().scale() > 2) throw new BizException("充值金额最多保留两位小数");
        amount = amount.setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(new BigDecimal("1")) < 0) throw new BizException("单笔充值金额不能低于 1 元");
        if (amount.compareTo(new BigDecimal("20000")) > 0) throw new BizException("单笔充值金额不能超过 20000 元");
        return amount;
    }

    private static long fen(BigDecimal yuan) {
        return yuan.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact();
    }

    private static BigDecimal fenToYuan(long fen) {
        return BigDecimal.valueOf(fen).movePointLeft(2).setScale(2, RoundingMode.HALF_UP);
    }

    private static long asLong(Object o, long fallback) {
        if (o == null) return fallback;
        if (o instanceof Number n) return n.longValue();
        try { return Long.parseLong(String.valueOf(o)); } catch (Exception e) { return fallback; }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    private static String trim(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }

    /** 解析微信 RFC3339 时间（如 2026-12-29T19:40:00+08:00），失败则返回当前时间 */
    private static LocalDateTime parseTime(String s) {
        if (s == null || s.isBlank()) return LocalDateTime.now();
        try {
            return OffsetDateTime.parse(s, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toLocalDateTime();
        } catch (Exception e) {
            try { return LocalDateTime.parse(s, DateTimeFormatter.ISO_LOCAL_DATE_TIME); } catch (Exception ex) { return LocalDateTime.now(); }
        }
    }
}
