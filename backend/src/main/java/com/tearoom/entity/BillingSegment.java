package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_billing_segment")
public class BillingSegment {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long billId;
    private Long sessionId;
    private Integer segmentType;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime segmentStart;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime segmentEnd;
    private Integer periodType;
    private BigDecimal unitPrice;
    private Integer durationMinutes;
    private BigDecimal amount;
    private Integer sortNo;
}
