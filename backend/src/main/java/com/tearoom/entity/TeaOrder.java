package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@TableName("t_tea_order")
public class TeaOrder {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String orderNo;
    private Long memberId;
    private Long itemId;
    private String itemName;
    private Integer qty;
    private BigDecimal servingGrams;
    private BigDecimal grams;
    private BigDecimal unitPrice;
    private BigDecimal totalAmount;
    /** 1 在线支付 2 余额支付 */
    private Integer payMethod;
    /** 1 待出茶 2 已出茶 3 已取消 */
    private Integer status;
    private Long sessionId;
    private String roomName;
    private String remark;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updatedAt;
}
