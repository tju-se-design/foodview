package com.foodview.account.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("notification")
public class NotificationEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long receiverId;

    private Long ticketId;

    private String bizType;

    private String title;

    private String content;

    private Boolean isRead;

    private LocalDateTime createdAt;
}
