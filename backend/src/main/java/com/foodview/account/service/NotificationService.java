package com.foodview.account.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.foodview.account.entity.NotificationEntity;
import com.foodview.account.enums.NotificationBizType;
import com.foodview.account.mapper.NotificationMapper;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.account.vo.NotificationPageVO;
import com.foodview.account.vo.NotificationVO;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 全站唯一站内通知契约（P1 提供，P3/P4 等业务域统一调用 notify(...) 写入，严禁自建通知表）。
 */
@Service
public class NotificationService {

    private static final int MAX_TITLE_LENGTH = 120;
    private static final int MAX_CONTENT_LENGTH = 500;

    private final NotificationMapper notificationMapper;
    private final DataScopeChecker dataScopeChecker;

    public NotificationService(NotificationMapper notificationMapper, DataScopeChecker dataScopeChecker) {
        this.notificationMapper = notificationMapper;
        this.dataScopeChecker = dataScopeChecker;
    }

    @Transactional(rollbackFor = Exception.class)
    public void notify(Long receiverId, Long ticketId, NotificationBizType bizType, String title, String content) {
        if (receiverId == null || bizType == null || title == null || title.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "通知接收人、类型与标题不能为空");
        }
        NotificationEntity entity = new NotificationEntity();
        entity.setReceiverId(receiverId);
        entity.setTicketId(ticketId);
        entity.setBizType(bizType.name());
        entity.setTitle(clamp(title.trim(), MAX_TITLE_LENGTH));
        entity.setContent(content == null ? "" : clamp(content.trim(), MAX_CONTENT_LENGTH));
        entity.setIsRead(false);
        notificationMapper.insert(entity);
    }

    @Transactional(readOnly = true)
    public NotificationPageVO listMyNotifications(Long accountId, String jti, Boolean isRead, long page, long size) {
        dataScopeChecker.requireActiveSession(accountId, jti);
        long safePage = Math.max(1L, page);
        long safeSize = Math.min(100L, Math.max(1L, size));

        LambdaQueryWrapper<NotificationEntity> query = new LambdaQueryWrapper<NotificationEntity>()
                .eq(NotificationEntity::getReceiverId, accountId)
                .orderByDesc(NotificationEntity::getCreatedAt)
                .orderByDesc(NotificationEntity::getId);
        if (isRead != null) {
            query.eq(NotificationEntity::getIsRead, isRead);
        }

        Page<NotificationEntity> mpPage = notificationMapper.selectPage(new Page<>(safePage, safeSize), query);
        Long unread = notificationMapper.selectCount(
                new LambdaQueryWrapper<NotificationEntity>()
                        .eq(NotificationEntity::getReceiverId, accountId)
                        .eq(NotificationEntity::getIsRead, false)
        );
        List<NotificationVO> records = mpPage.getRecords().stream().map(NotificationVO::from).toList();
        return new NotificationPageVO(records, mpPage.getTotal(), safePage, safeSize, unread == null ? 0L : unread);
    }

    @Transactional(rollbackFor = Exception.class)
    public void markRead(Long accountId, String jti, Long notificationId) {
        dataScopeChecker.requireActiveSession(accountId, jti);
        NotificationEntity entity = notificationMapper.selectById(notificationId);
        if (entity == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "通知不存在");
        }
        if (!accountId.equals(entity.getReceiverId())) {
            throw new BizException(ErrorCode.FORBIDDEN, "无权操作他人的站内通知");
        }
        if (!Boolean.TRUE.equals(entity.getIsRead())) {
            notificationMapper.update(
                    null,
                    new UpdateWrapper<NotificationEntity>()
                            .eq("id", notificationId)
                            .eq("receiver_id", accountId)
                            .eq("is_read", false)
                            .set("is_read", true)
            );
        }
    }

    private static String clamp(String text, int maxLength) {
        if (text.codePointCount(0, text.length()) <= maxLength) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, maxLength - 3)) + "...";
    }
}
