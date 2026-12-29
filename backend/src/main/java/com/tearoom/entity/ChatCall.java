package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_chat_call")
public class ChatCall {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long conversationId;
    /** MEMBER / STAFF */
    private String callerType;
    private Long callerId;
    private String callerName;
    private String calleeType;
    private Long calleeId;
    private String calleeName;
    /** RINGING / ACCEPTED / REJECTED / ENDED / CANCELED / MISSED */
    private String status;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime acceptedAt;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime endedAt;
}
