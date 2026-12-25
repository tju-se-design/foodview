package com.foodview.account.service;

import com.foodview.account.dto.CreateInternalAccountDTO;
import com.foodview.account.dto.UpdateAccountStatusDTO;
import com.foodview.account.entity.AccountEntity;
import com.foodview.account.enums.AccountRole;
import com.foodview.account.enums.AccountStatus;
import com.foodview.account.mapper.AccountMapper;
import com.foodview.account.mapper.UserSessionMapper;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.account.vo.AccountVO;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminAccountServiceTest {

    private AccountMapper accountMapper;
    private UserSessionMapper userSessionMapper;
    private DataScopeChecker dataScopeChecker;
    private AdminAccountService service;

    @BeforeEach
    void setUp() {
        accountMapper = mock(AccountMapper.class);
        userSessionMapper = mock(UserSessionMapper.class);
        dataScopeChecker = mock(DataScopeChecker.class);
        service = new AdminAccountService(accountMapper, userSessionMapper, new BCryptPasswordEncoder(), dataScopeChecker);
    }

    @Test
    void rejectsStallStaffWithoutBoundStallPerUc602Alt1a() {
        CreateInternalAccountDTO dto = new CreateInternalAccountDTO(
                "stall_bad", "InitPass#2026", AccountRole.STALL_STAFF, "缺档口员工", 1L, null
        );
        BizException ex = assertThrows(BizException.class, () -> service.createInternalAccount(1L, "jti-op", dto));
        assertEquals(ErrorCode.INVALID_PARAM, ex.getErrorCode());
    }

    @Test
    void createsValidStallStaffWithBcryptAndMustChangePassword() {
        when(accountMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            AccountEntity e = inv.getArgument(0);
            e.setId(55L);
            return 1;
        }).when(accountMapper).insert(any(AccountEntity.class));

        CreateInternalAccountDTO dto = new CreateInternalAccountDTO(
                "stall_ok", "InitPass#2026", AccountRole.STALL_STAFF, "二楼砂锅窗口", 1L, 8L
        );
        AccountVO vo = service.createInternalAccount(1L, "jti-op", dto);

        assertEquals(55L, vo.id());
        assertEquals("STALL_STAFF", vo.role());
        assertEquals(1L, vo.boundCanteenId());
        assertEquals(8L, vo.boundStallId());
        assertTrue(vo.mustChangePassword());
    }

    @Test
    void rejectsDuplicateUsernameWith409Conflict() {
        when(accountMapper.selectCount(any())).thenReturn(1L);

        CreateInternalAccountDTO dto = new CreateInternalAccountDTO(
                "dup_admin", "InitPass#2026", AccountRole.CANTEEN_ADMIN, "重复管理员", 1L, null
        );
        BizException ex = assertThrows(BizException.class, () -> service.createInternalAccount(1L, "jti-op", dto));
        assertEquals(ErrorCode.USERNAME_ALREADY_EXISTS, ex.getErrorCode());
        assertEquals(409, ex.getErrorCode().httpStatus().value());
    }

    @Test
    void disablingAccountRevokesActiveSessionsImmediately() {
        AccountEntity target = new AccountEntity();
        target.setId(60L);
        target.setRole(AccountRole.STALL_STAFF.name());
        target.setStatus(AccountStatus.ACTIVE.name());
        when(accountMapper.selectById(60L)).thenReturn(target);

        AccountVO vo = service.updateAccountStatus(1L, "jti-op", 60L, new UpdateAccountStatusDTO(AccountStatus.DISABLED));

        assertEquals("DISABLED", vo.status());
        verify(accountMapper).updateById(target);
        verify(userSessionMapper).update(isNull(), any());
    }
}
