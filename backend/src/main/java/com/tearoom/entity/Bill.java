package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@TableName("t_bill")
public class Bill {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String billNo;
    private Long sessionId;
    private Long bookingId;
    private Long memberId;
    private BigDecimal originalAmount;
    private BigDecimal memberDiscount;
    private BigDecimal couponDiscount;
    private BigDecimal manualDiscount;
    private String adjustReason;
    private Long adjustBy;
    private BigDecimal payableAmount;
    private BigDecimal paidAmount;
    private Integer payMethod;
    private Integer payStatus;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime settledAt;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;

    @TableField(exist = false)
    private List<BillingSegment> segments;
    @TableField(exist = false)
    private String memberName;
    @TableField(exist = false)
    private String roomName;
    @TableField(exist = false)
    private String bookingNo;
    @TableField(exist = false)
    private Integer totalMinutes;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField(exist = false)
    private LocalDateTime checkinTime;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    @TableField(exist = false)
    private LocalDateTime checkoutTime;
}
