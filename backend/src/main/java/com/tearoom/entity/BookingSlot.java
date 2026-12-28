package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_booking_slot")
public class BookingSlot {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long bookingId;
    private Long roomId;
    private LocalDateTime slotStart;
    private Integer slotMinutes;
}
