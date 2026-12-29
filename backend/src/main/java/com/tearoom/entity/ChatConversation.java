package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_chat_conversation")
public class ChatConversation {
    @TableId(type = IdType.AUTO)
    private Long id;
    /** SERVICE 顾客↔客服 / INTERNAL 员工之间 */
    private String convType;
    /** SERVICE 会话对应的会员 */
    private Long memberId;
    /** INTERNAL 会话中员工 id 较小 / 较大的一方 */
    private Long staffLowId;
    private Long staffHighId;
    private String lastContent;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime lastTime;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime createdAt;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updatedAt;
}
