package com.foodview.account.vo;

import com.foodview.account.entity.NotificationEntity;
import com.foodview.account.security.JwtService;

public record NotificationVO(
        Long id,
        Long ticketId,
        String bizType,
        String title,
        String content,
        boolean isRead,
        String createdAt
) {
    public static NotificationVO from(NotificationEntity entity) {
        return new NotificationVO(
                entity.getId(),
                entity.getTicketId(),
                entity.getBizType(),
                entity.getTitle(),
                entity.getContent(),
                Boolean.TRUE.equals(entity.getIsRead()),
                entity.getCreatedAt() == null ? null : entity.getCreatedAt().format(JwtService.TIME_FORMATTER)
        );
    }
}
