package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_tea_item")
public class TeaItem {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String teaCode;
    private String teaName;
    private String category;
    /** 每份价格（元） */
    private BigDecimal price;
    /** 每份克数 */
    private BigDecimal servingGrams;
    /** 店内库存（克） */
    private BigDecimal stockGrams;
    private String description;
    /** 1 上架 / 0 下架 */
    private Integer status;
    private Integer sortNo;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updatedAt;
}
