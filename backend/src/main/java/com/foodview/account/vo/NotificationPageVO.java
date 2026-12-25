package com.foodview.account.vo;

import java.util.List;

public record NotificationPageVO(
        List<NotificationVO> records,
        long total,
        long page,
        long size,
        long unreadCount
) {
}
