package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_chat_read")
public class ChatRead {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long conversationId;
    /** MEMBER / STAFF */
    private String readerType;
    private Long readerId;
    private Long lastReadMessageId;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updatedAt;
}
