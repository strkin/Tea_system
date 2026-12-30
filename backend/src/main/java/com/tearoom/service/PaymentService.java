package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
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
import com.tearoom.pay.PaymentGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 统一支付服务（只依赖 {@link PaymentGateway} 接口，不绑定任何具体支付服务商）。
 * <ul>
 *   <li>当前默认通道：{@code MockPaymentGateway}（本地模拟支付，不接入真实支付系统）；</li>
 *   <li>业务类型：BOOKING 订厢支付、RECHARGE 储值充值；支持 JSAPI（小程序）与 NATIVE（扫码）渠道；</li>
 *   <li>支付成功由模拟支付、主动查单（真实通道预留）或异步回调（真实通道预留）统一调用
 *       {@link PaymentSuccessService} 幂等履约；</li>
 *   <li>接入真实支付：新增 {@link PaymentGateway} 实现并切换 {@code payment.provider}，本类与接口协议无需改动。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");

    private final PaymentOrderMapper orderMapper;
    private final PaymentRefundMapper refundMapper;
    private final MemberOpenidMapper openidMapper;
    private final BookingMapper bookingMapper;
    /** 仅用于 /api/pay/config 返回小程序登录模式（与支付通道无关） */
    private final WechatProperties wechatProps;
    private final PaymentGateway gateway;
    private final PaymentSuccessService successService;

    // ==================== 配置 ====================

    public Map<String, Object> config() {
        String payMode = gateway.provider();
        String loginMode = wechatProps.loginConfigured() ? "WECHAT" : (wechatProps.isMockEnabled() ? "MOCK" : "UNCONFIGURED");
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("mode", payMode);
        res.put("mock", gateway.mock());
        res.put("payMode", payMode);
        res.put("provider", payMode);
        res.put("loginMode", loginMode);
        res.put("appId", wechatProps.getAppId() == null || wechatProps.getAppId().isBlank() ? null : wechatProps.getAppId());
        res.put("channels", gateway.channels());
        res.put("currency", "CNY");
        res.put("notifyConfigured", gateway.supportsNotify());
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
        if (!gateway.channels().contains(channel)) throw new BizException("不支持的支付渠道：" + channel);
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

        // 复用短时间内的同业务待支付单，避免重复下单
        PaymentOrder existing = findPending(user.memberId(), bizType, bizId, channel, amount);
        if (existing != null) {
            boolean usable;
            if (gateway.mock()) {
                usable = true;
            } else {
                // 真实通道：需要已拿到预下单凭据且未过期（预留协议）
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

        // 调用支付通道预下单；模拟通道无需预下单（返回空），真实通道返回 prepayId / codeUrl
        try {
            MemberOpenid bind = openidMapper.selectOne(new LambdaQueryWrapper<MemberOpenid>()
                    .eq(MemberOpenid::getMemberId, user.memberId()).last("limit 1"));
            String openid = bind == null ? null : bind.getOpenid();
            Map<String, String> prepay = gateway.prepay(new PaymentGateway.PayRequest(
                    o.getPayNo(), description, o.getAmount(), channel, openid));
            if (prepay != null && !prepay.isEmpty()) {
                if (prepay.get("prepayId") != null) o.setPrepayId(prepay.get("prepayId"));
                if (prepay.get("codeUrl") != null) o.setCodeUrl(prepay.get("codeUrl"));
                o.setUpdatedAt(LocalDateTime.now());
                orderMapper.updateById(o);
            }
        } catch (RuntimeException e) {
            o.setStatus("FAILED");
            o.setUpdatedAt(LocalDateTime.now());
            orderMapper.updateById(o);
            if (e instanceof BizException be) throw be;
            throw new BizException("支付下单失败：" + e.getMessage());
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
        // 真实通道支持主动查单补单（预留）；模拟通道 query 返回 null，直接返回本地状态
        if ("PENDING".equals(o.getStatus())) {
            try {
                PaymentGateway.PayResult q = gateway.query(payNo);
                if (q != null && q.success()) {
                    BigDecimal paid = q.paidAmount() == null ? o.getAmount() : q.paidAmount();
                    PaymentOrder done = successService.complete(payNo, q.transactionId(), paid, q.payerOpenid(), q.paidAt());
                    return view(done);
                } else if (q != null && q.closed()) {
                    LocalDateTime now = LocalDateTime.now();
                    orderMapper.update(null, new LambdaUpdateWrapper<PaymentOrder>()
                            .eq(PaymentOrder::getId, o.getId()).eq(PaymentOrder::getStatus, "PENDING")
                            .set(PaymentOrder::getStatus, "CLOSED")
                            .set(PaymentOrder::getClosedAt, now)
                            .set(PaymentOrder::getUpdatedAt, now));
                    o = orderMapper.selectById(o.getId());
                }
            } catch (BizException e) {
                log.warn("查询支付单 {} 状态失败：{}", payNo, e.getMessage());
            }
        }
        return view(o);
    }

    public Map<String, Object> mockPay(LoginUser user, String payNo) {
        if (!gateway.mock()) throw new BizException(403, "当前支付通道不支持模拟支付");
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
        // 通过支付通道退款：模拟通道同步成功；真实通道按其返回状态落库
        PaymentGateway.RefundResult rr = gateway.refund(new PaymentGateway.RefundRequest(
                o.getPayNo(), refundNo, paid, amount, reason));
        if (rr == null) throw new BizException("支付通道未返回退款结果");
        String refundId = rr.refundId();
        String st = rr.status();
        String status;
        if ("SUCCESS".equalsIgnoreCase(st)) status = "SUCCESS";
        else if ("CLOSED".equalsIgnoreCase(st) || "FAILED".equalsIgnoreCase(st) || "ABNORMAL".equalsIgnoreCase(st)) status = "FAILED";
        else status = "PROCESSING";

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
            try {
                gateway.close(o.getPayNo());
            } catch (Exception e) {
                log.warn("关闭支付单 {} 失败：{}", o.getPayNo(), e.getMessage());
                continue;
            }
            markClosed(o);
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

    // ==================== 内部辅助 ====================

    private Map<String, Object> view(PaymentOrder o) {
        boolean mock = gateway.mock();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("payNo", o.getPayNo());
        res.put("bizType", o.getBizType());
        res.put("bizId", o.getBizId());
        res.put("memberId", o.getMemberId());
        res.put("amount", o.getAmount());
        res.put("channel", o.getChannel());
        res.put("status", o.getStatus());
        res.put("mock", mock);
        res.put("mode", gateway.provider());
        res.put("transactionId", o.getTransactionId());
        res.put("paidAmount", o.getPaidAmount());
        res.put("paidAt", o.getPaidAt());
        res.put("createdAt", o.getCreatedAt());
        BigDecimal paid = o.getPaidAmount() != null ? o.getPaidAmount() : o.getAmount();
        BigDecimal refunded = sumRefund(o.getPayNo(), "SUCCESS");
        BigDecimal frozen = refundedOrProcessingSum(o.getPayNo());
        res.put("refundedAmount", refunded);
        res.put("refundableAmount", paid.subtract(frozen).max(ZERO));
        // 真实通道预留字段：payParams 供小程序 wx.requestPayment 调起支付，codeUrl 供扫码支付展示
        res.put("payParams", null);
        res.put("codeUrl", null);
        if (!mock && "PENDING".equals(o.getStatus())) {
            Map<String, Object> payParams = gateway.clientPayParams(new PaymentGateway.PaymentCredentials(
                    o.getPayNo(), o.getChannel(), o.getPrepayId(), o.getCodeUrl()));
            if (payParams != null) res.put("payParams", payParams);
            if ("NATIVE".equals(o.getChannel()) && o.getCodeUrl() != null) res.put("codeUrl", o.getCodeUrl());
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

    private static String trim(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }
}
