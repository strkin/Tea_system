package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_notification")
public class Notification {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String receiverType;
    private Long receiverId;
    private String type;
    private String refKey;
    /** 会话归属的业务类型：BOOKING 订厢 / TEA 存茶 / WALLET 账户 */
    private String bizType;
    /** 业务对象主键，与 bizType 一起决定消息归属哪个会话 */
    private Long bizId;
    private String title;
    private String content;
    private Integer readFlag;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;
}
