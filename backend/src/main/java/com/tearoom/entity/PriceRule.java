package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

@Data
@TableName("t_price_rule")
public class PriceRule {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long roomId;
    private Integer dayType;
    private Integer periodType;
    @JsonFormat(pattern = "HH:mm")
    private LocalTime startTime;
    @JsonFormat(pattern = "HH:mm")
    private LocalTime endTime;
    private BigDecimal unitPrice;
    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;
    private Integer status;
}
