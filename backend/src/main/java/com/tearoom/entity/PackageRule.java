package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@TableName("t_package_rule")
public class PackageRule {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long roomId;
    private BigDecimal packageHours;
    private BigDecimal packagePrice;
    private Integer stepMinutes;
    private BigDecimal stepPrice;
    private BigDecimal startPrice;
    private BigDecimal minSpend;
    private LocalDate effectiveFrom;
    private LocalDate effectiveTo;
    private Integer status;
}
