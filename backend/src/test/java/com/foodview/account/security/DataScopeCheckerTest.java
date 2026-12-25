package com.foodview.account.security;

import com.foodview.account.entity.AccountEntity;
import com.foodview.account.entity.UserSessionEntity;
import com.foodview.account.enums.AccountRole;
import com.foodview.account.enums.AccountStatus;
import com.foodview.account.mapper.AccountMapper;
import com.foodview.account.mapper.UserSessionMapper;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DataScopeCheckerTest {

    private AccountMapper accountMapper;
    private UserSessionMapper userSessionMapper;
    private DataScopeChecker checker;

    @BeforeEach
    void setUp() {
        accountMapper = mock(AccountMapper.class);
        userSessionMapper = mock(UserSessionMapper.class);
        checker = new DataScopeChecker(accountMapper, userSessionMapper);
    }

    @Test
    void disabledAccountIsImmediatelyRejectedWith403() {
        AccountEntity disabled = account(10L, AccountRole.STALL_STAFF, AccountStatus.DISABLED, 1L, 100L);
        when(accountMapper.selectById(10L)).thenReturn(disabled);

        BizException ex = assertThrows(BizException.class, () -> checker.assertStallAccess(10L, 100L, 1L));
        assertEquals(ErrorCode.ACCOUNT_DISABLED, ex.getErrorCode());
        assertEquals(403, ex.getErrorCode().httpStatus().value());
    }

    @Test
    void stallStaffCanOnlyAccessBoundStallAndRejectedAfterReassignment() {
        AccountEntity staff = account(11L, AccountRole.STALL_STAFF, AccountStatus.ACTIVE, 1L, 202L);
        when(accountMapper.selectById(11L)).thenReturn(staff);

        AccountEntity allowed = checker.assertStallAccess(11L, 202L, 1L);
        assertEquals(11L, allowed.getId());

        // 模拟调岗或跨档口访问原档口 101L -> 实时查库立返 403 DATA_SCOPE_FORBIDDEN
        BizException ex = assertThrows(BizException.class, () -> checker.assertStallAccess(11L, 101L, 1L));
        assertEquals(ErrorCode.DATA_SCOPE_FORBIDDEN, ex.getErrorCode());
    }

    @Test
    void canteenAdminCanAccessOwnCanteenStallsButNotOtherCanteen() {
        AccountEntity admin = account(12L, AccountRole.CANTEEN_ADMIN, AccountStatus.ACTIVE, 2L, null);
        when(accountMapper.selectById(12L)).thenReturn(admin);

        assertEquals(12L, checker.assertStallAccess(12L, 999L, 2L).getId());
        assertEquals(12L, checker.assertCanteenAccess(12L, 2L).getId());

        BizException ex = assertThrows(BizException.class, () -> checker.assertCanteenAccess(12L, 3L));
        assertEquals(ErrorCode.DATA_SCOPE_FORBIDDEN, ex.getErrorCode());
    }

    @Test
    void schoolAdminHasReadAccessAcrossAllCanteensButCannotWriteCanteen() {
        AccountEntity schoolAdmin = account(13L, AccountRole.SCHOOL_ADMIN, AccountStatus.ACTIVE, null, null);
        when(accountMapper.selectById(13L)).thenReturn(schoolAdmin);

        assertEquals(13L, checker.assertCanteenReadAccess(13L, 5L).getId());
        BizException ex = assertThrows(BizException.class, () -> checker.assertCanteenAccess(13L, 5L));
        assertEquals(ErrorCode.DATA_SCOPE_FORBIDDEN, ex.getErrorCode());
    }

    @Test
    void revokedSessionReturnsUnauthorized() {
        AccountEntity active = account(14L, AccountRole.STUDENT, AccountStatus.ACTIVE, null, null);
        UserSessionEntity revoked = new UserSessionEntity();
        revoked.setAccountId(14L);
        revoked.setJti("jti-revoked");
        revoked.setRevokedAt(LocalDateTime.now());
        when(accountMapper.selectById(14L)).thenReturn(active);
        when(userSessionMapper.selectOne(any())).thenReturn(revoked);

        BizException ex = assertThrows(BizException.class, () -> checker.requireActiveSession(14L, "jti-revoked"));
        assertEquals(ErrorCode.UNAUTHORIZED, ex.getErrorCode());
    }

    private static AccountEntity account(Long id, AccountRole role, AccountStatus status, Long canteenId, Long stallId) {
        AccountEntity e = new AccountEntity();
        e.setId(id);
        e.setRole(role.name());
        e.setStatus(status.name());
        e.setBoundCanteenId(canteenId);
        e.setBoundStallId(stallId);
        return e;
    }
}
