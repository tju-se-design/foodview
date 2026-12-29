package com.foodview.feedback.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("ticket_log")
public class TicketLogEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long ticketId;
    private String toStatus;
    private Long operatorId;
    private String publicNote;
    private LocalDateTime createdAt;
}
