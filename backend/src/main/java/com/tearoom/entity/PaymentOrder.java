package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_payment_order")
public class PaymentOrder {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 商户支付单号（微信 out_trade_no） */
    private String payNo;
    /** BOOKING 订厢 / RECHARGE 储值充值 */
    private String bizType;
    private Long bizId;
    private Long memberId;
    private BigDecimal amount;
    /** JSAPI 小程序 / NATIVE 扫码 */
    private String channel;
    /** PENDING / SUCCESS / CLOSED / FAILED / REFUNDED */
    private String status;
    private String prepayId;
    private String codeUrl;
    private String transactionId;
    private String payerOpenid;
    private BigDecimal paidAmount;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime paidAt;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime closedAt;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updatedAt;
}
