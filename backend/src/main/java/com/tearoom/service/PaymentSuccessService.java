package com.tearoom.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.tearoom.common.BizException;
import com.tearoom.common.LoginUser;
import com.tearoom.entity.Booking;
import com.tearoom.entity.PaymentOrder;
import com.tearoom.mapper.BookingMapper;
import com.tearoom.mapper.PaymentOrderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;

/**
 * 支付成功后的幂等履约处理：订厢支付 / 储值充值。
 * 由支付回调、主动查单补单与模拟支付共用，依靠行锁 + 状态条件更新防止重复入账。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentSuccessService {
    private final PaymentOrderMapper orderMapper;
    private final BookingMapper bookingMapper;
    private final BookingService bookingService;
    private final WalletService walletService;

    @Transactional
    public PaymentOrder complete(String payNo, String transactionId, BigDecimal paidAmount, String payerOpenid, LocalDateTime paidAt) {
        PaymentOrder o = orderMapper.selectOne(new LambdaQueryWrapper<PaymentOrder>()
                .eq(PaymentOrder::getPayNo, payNo).last("limit 1 for update"));
        if (o == null) throw new BizException("支付单不存在：" + payNo);
        if ("SUCCESS".equals(o.getStatus())) return o;
        if (!"PENDING".equals(o.getStatus())) throw new BizException("支付单状态不允许支付：" + o.getStatus());
        if (paidAmount == null || paidAmount.setScale(2, RoundingMode.HALF_UP).compareTo(o.getAmount()) != 0) {
            throw new BizException("支付金额与支付单金额不一致");
        }
        LocalDateTime now = LocalDateTime.now();
        String txId = transactionId == null || transactionId.isBlank() ? o.getPayNo() : transactionId;
        int rows = orderMapper.update(null, new LambdaUpdateWrapper<PaymentOrder>()
                .eq(PaymentOrder::getId, o.getId()).eq(PaymentOrder::getStatus, "PENDING")
                .set(PaymentOrder::getStatus, "SUCCESS")
                .set(PaymentOrder::getTransactionId, txId)
                .set(PaymentOrder::getPaidAmount, paidAmount.setScale(2, RoundingMode.HALF_UP))
                .set(PaymentOrder::getPayerOpenid, payerOpenid)
                .set(PaymentOrder::getPaidAt, paidAt == null ? now : paidAt)
                .set(PaymentOrder::getUpdatedAt, now));
        if (rows == 0) return orderMapper.selectById(o.getId());

        if ("BOOKING".equals(o.getBizType())) {
            Booking b = o.getBizId() == null ? null : bookingMapper.selectById(o.getBizId());
            if (b == null) throw new BizException("订厢单不存在");
            if (b.getStatus() != null && b.getStatus() == 0) {
                BigDecimal total = b.getTotalAmount() == null ? BigDecimal.ZERO : b.getTotalAmount();
                BigDecimal paid = b.getPaidAmount() == null ? BigDecimal.ZERO : b.getPaidAmount();
                BigDecimal due = total.subtract(paid).setScale(2, RoundingMode.HALF_UP);
                if (due.compareTo(o.getAmount()) != 0) {
                    throw new BizException("订厢单金额已变化（应付 ￥" + due + "，支付单 ￥" + o.getAmount() + "），请联系门店处理");
                }
                LoginUser system = new LoginUser(0L, "SYSTEM", "微信支付", null, null);
                bookingService.pay(o.getBizId(), "ONLINE", system);
            }
        } else if ("RECHARGE".equals(o.getBizType())) {
            walletService.selfRecharge(o.getMemberId(), o.getAmount());
        } else {
            throw new BizException("不支持的支付业务类型：" + o.getBizType());
        }
        return orderMapper.selectById(o.getId());
    }
}
