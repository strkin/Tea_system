package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_payment_refund")
public class PaymentRefund {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 商户退款单号（微信 out_refund_no） */
    private String refundNo;
    private String payNo;
    private BigDecimal amount;
    /** PROCESSING / SUCCESS / FAILED */
    private String status;
    private String reason;
    private String refundId;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updatedAt;
}
