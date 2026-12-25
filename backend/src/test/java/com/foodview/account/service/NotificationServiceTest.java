package com.foodview.account.service;

import com.foodview.account.entity.NotificationEntity;
import com.foodview.account.enums.NotificationBizType;
import com.foodview.account.mapper.NotificationMapper;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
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
    void notifyPersistsUnreadNotificationAndClampsOverlongFields() {
        String overlongTitle = "标".repeat(150);
        String overlongContent = "内".repeat(600);
        service.notify(101L, 3042L, NotificationBizType.TICKET_REPLIED, overlongTitle, overlongContent);

        ArgumentCaptor<NotificationEntity> captor = ArgumentCaptor.forClass(NotificationEntity.class);
        verify(notificationMapper).insert(captor.capture());
        assertEquals(120, captor.getValue().getTitle().length());
        assertEquals(500, captor.getValue().getContent().length());
        assertTrue(captor.getValue().getTitle().endsWith("..."));
        assertTrue(captor.getValue().getContent().endsWith("..."));
    }

    @Test
    void markReadAllowsOwnerAndForbidsOtherUsersWith403() {
        NotificationEntity entity = new NotificationEntity();
        entity.setId(7L);
        entity.setReceiverId(101L);
        entity.setIsRead(false);
        when(notificationMapper.selectById(7L)).thenReturn(entity);

        BizException ex = assertThrows(BizException.class, () -> service.markRead(202L, "jti-202", 7L));
        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());

        service.markRead(101L, "jti-101", 7L);
        assertTrue(entity.getIsRead());
        verify(notificationMapper).updateById(entity);
    }
}
