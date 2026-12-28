package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("t_tea_storage")
public class TeaStorage {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long memberId;
    private String canNo;
    private String teaName;
    private String category;
    private BigDecimal totalGrams;
    private BigDecimal remainingGrams;
    private LocalDate storageDate;
    private Integer shelfLifeDays;
    private LocalDate expireDate;
    private Integer status;
    private String remark;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updatedAt;

    @TableField(exist = false)
    private String memberName;
    @TableField(exist = false)
    private Long daysLeft;
    @TableField(exist = false)
    private Boolean nearExpire;
}
