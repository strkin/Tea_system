package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_store_status")
public class StoreStatus {
    @TableId(type = IdType.INPUT)
    private Long id;
    /** 1 营业中 / 0 店铺停业中 */
    private Integer isOpen;
    private String restReason;
    private Long updatedBy;
    private String updatedByName;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updatedAt;
}
