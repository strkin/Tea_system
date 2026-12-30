package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_tea_stock_log")
public class TeaStockLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long itemId;
    /** 1入库 2售出 3报损 4盘点 5取消退回 */
    private Integer changeType;
    private BigDecimal changeGrams;
    private BigDecimal beforeGrams;
    private BigDecimal afterGrams;
    private String operatorType;
    private Long operatorId;
    private String operatorName;
    private String remark;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;
}
