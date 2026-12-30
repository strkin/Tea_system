package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_message_audit")
public class MessageAudit {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** MEMBER 顾客 / STAFF 员工 */
    private String senderType;
    private Long senderId;
    private String senderName;
    private Long conversationId;
    private String content;
    private String category;
    private String matchedTerm;
    private String warning;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;
}
