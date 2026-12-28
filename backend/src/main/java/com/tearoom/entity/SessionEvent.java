package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_session_event")
public class SessionEvent {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long sessionId;
    private String eventType;
    private LocalDateTime eventTime;
    private Long fromRoomId;
    private Long toRoomId;
    private Long operatorId;
    private String remark;
}
