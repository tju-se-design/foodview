package com.foodview.account.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.foodview.account.entity.NotificationEntity;
import com.foodview.account.enums.NotificationBizType;
import com.foodview.account.mapper.NotificationMapper;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.account.vo.NotificationPageVO;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationServiceTest {

    private NotificationMapper notificationMapper;
    private DataScopeChecker dataScopeChecker;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        notificationMapper = mock(NotificationMapper.class);
        dataScopeChecker = mock(DataScopeChecker.class);
        service = new NotificationService(notificationMapper, dataScopeChecker);
    }

    @Test
    void notifyValidatesInputsAndClampsOverlongFieldsAndNullContent() {
        assertEquals(ErrorCode.INVALID_PARAM, assertThrows(BizException.class,
                () -> service.notify(null, 1L, NotificationBizType.TICKET_REPLIED, "t", "c")).getErrorCode());
        assertEquals(ErrorCode.INVALID_PARAM, assertThrows(BizException.class,
                () -> service.notify(1L, 1L, null, "t", "c")).getErrorCode());
        assertEquals(ErrorCode.INVALID_PARAM, assertThrows(BizException.class,
                () -> service.notify(1L, 1L, NotificationBizType.TICKET_REPLIED, "   ", "c")).getErrorCode());

        service.notify(101L, null, NotificationBizType.PROPOSAL_AUDITED, "短标题", null);
        String overlongTitle = "标".repeat(150);
        String overlongContent = "内".repeat(600);
        service.notify(101L, 3042L, NotificationBizType.TICKET_REPLIED, overlongTitle, overlongContent);

        ArgumentCaptor<NotificationEntity> captor = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notificationMapper, org.mockito.Mockito.times(2)).insert(captor.capture());
        List<NotificationEntity> saved = captor.getAllValues();
        assertEquals("", saved.get(0).getContent());
        assertEquals(120, saved.get(1).getTitle().length());
        assertEquals(500, saved.get(1).getContent().length());
        assertTrue(saved.get(1).getTitle().endsWith("..."));
        assertTrue(saved.get(1).getContent().endsWith("..."));
    }

    @Test
    void preservesCodePointsAtTitleAndContentLimits() {
        String title = "题".repeat(116) + "🍚".repeat(4);
        String content = "菜".repeat(496) + "🍛".repeat(4);
        service.notify(101L, null, NotificationBizType.PROPOSAL_AUDITED, title, content);
        service.notify(101L, null, NotificationBizType.PROPOSAL_AUDITED, title + "尾", content + "尾");

        ArgumentCaptor<NotificationEntity> saved = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notificationMapper, org.mockito.Mockito.times(2)).insert(saved.capture());
        assertEquals(title, saved.getAllValues().get(0).getTitle());
        assertEquals(content, saved.getAllValues().get(0).getContent());
        assertEquals("题".repeat(116) + "🍚...", saved.getValue().getTitle());
        assertEquals("菜".repeat(496) + "🍛...", saved.getValue().getContent());
    }

    @Test
    void listMyNotificationsClampsPaginationBoundsAndReturnsUnreadCount() {
        NotificationEntity item = new NotificationEntity();
        item.setId(1L);
        item.setReceiverId(101L);
        item.setTicketId(50L);
        item.setBizType(NotificationBizType.TICKET_REPLIED.name());
        item.setTitle("已回复");
        item.setContent("详情");
        item.setIsRead(false);
        item.setCreatedAt(LocalDateTime.of(2026, 12, 26, 9, 0, 0));

        Page<NotificationEntity> page = new Page<>(1, 100);
        page.setRecords(List.of(item));
        page.setTotal(1);
        when(notificationMapper.selectPage(any(), any())).thenReturn(page);
        when(notificationMapper.selectCount(any())).thenReturn(1L, (Long) null);

        NotificationPageVO res1 = service.listMyNotifications(101L, "jti-101", false, 0, 999);
        assertEquals(1, res1.page());
        assertEquals(100, res1.size());
        assertEquals(1, res1.unreadCount());
        assertEquals("2026-12-26 09:00:00", res1.records().get(0).createdAt());

        NotificationPageVO res2 = service.listMyNotifications(101L, "jti-101", null, 2, -5);
        assertEquals(2, res2.page());
        assertEquals(1, res2.size());
        assertEquals(0, res2.unreadCount());
    }

    @Test
    void markReadHandlesNotFoundForbiddenIdempotentAlreadyReadAndUnread() {
        when(notificationMapper.selectById(99L)).thenReturn(null);
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(BizException.class,
                () -> service.markRead(101L, "jti-101", 99L)).getErrorCode());

        NotificationEntity unread = new NotificationEntity();
        unread.setId(7L);
        unread.setReceiverId(101L);
        unread.setIsRead(false);
        when(notificationMapper.selectById(7L)).thenReturn(unread);

        BizException ex = assertThrows(BizException.class, () -> service.markRead(202L, "jti-202", 7L));
        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());

        service.markRead(101L, "jti-101", 7L);
        verify(notificationMapper).update(isNull(), any());

        // 已读通知重复标记幂等，不触发多余 DB 更新
        NotificationEntity alreadyRead = new NotificationEntity();
        alreadyRead.setId(8L);
        alreadyRead.setReceiverId(101L);
        alreadyRead.setIsRead(true);
        when(notificationMapper.selectById(8L)).thenReturn(alreadyRead);
        service.markRead(101L, "jti-101", 8L);
        verify(notificationMapper, never()).updateById(any(NotificationEntity.class));
    }
}
