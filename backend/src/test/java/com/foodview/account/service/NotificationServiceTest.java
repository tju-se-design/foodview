package com.foodview.account.service;

import com.foodview.account.entity.NotificationEntity;
import com.foodview.account.enums.NotificationBizType;
import com.foodview.account.mapper.NotificationMapper;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
    void notifyPersistsUnreadNotificationRecord() {
        service.notify(101L, 3042L, NotificationBizType.TICKET_REPLIED, "反馈已有回复", "档口已处理分量不足问题");
        verify(notificationMapper).insert(any(NotificationEntity.class));
    }

    @Test
    void markReadAllowsOwnerAndForbidsOtherUsersWith403() {
        NotificationEntity entity = new NotificationEntity();
        entity.setId(7L);
        entity.setReceiverId(101L);
        entity.setIsRead(false);
        when(notificationMapper.selectById(7L)).thenReturn(entity);

        BizException ex = assertThrows(BizException.class, () -> service.markRead(202L, 7L));
        assertEquals(ErrorCode.FORBIDDEN, ex.getErrorCode());

        service.markRead(101L, 7L);
        assertTrue(entity.getIsRead());
        verify(notificationMapper).updateById(entity);
    }
}
