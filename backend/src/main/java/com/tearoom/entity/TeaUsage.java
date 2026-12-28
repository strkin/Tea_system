package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_tea_usage")
public class TeaUsage {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long storageId;
    private Long memberId;
    private BigDecimal grams;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime usedAt;
    private Long operatorId;
    private Long sessionId;
    private String remark;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;

    @TableField(exist = false)
    private String operatorName;
    @TableField(exist = false)
    private String teaName;
    @TableField(exist = false)
    private String canNo;
}
