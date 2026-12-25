package com.foodview.account.vo;

import com.foodview.account.entity.NotificationEntity;

import java.time.format.DateTimeFormatter;

public record NotificationVO(
        Long id,
        Long ticketId,
        String bizType,
        String title,
        String content,
        boolean isRead,
        String createdAt
) {
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public static NotificationVO from(NotificationEntity entity) {
        return new NotificationVO(
                entity.getId(),
                entity.getTicketId(),
                entity.getBizType(),
                entity.getTitle(),
                entity.getContent(),
                Boolean.TRUE.equals(entity.getIsRead()),
                entity.getCreatedAt() == null ? null : entity.getCreatedAt().format(FORMATTER)
        );
    }
}
