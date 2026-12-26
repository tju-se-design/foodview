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
        UserSessionEntity active = new UserSessionEntity();
        active.setExpiredAt(LocalDateTime.now(JwtService.APP_ZONE).plusDays(1));
        when(userSessionMapper.selectOne(any())).thenReturn(active);
        checker = new DataScopeChecker(accountMapper, userSessionMapper);
    }

    @Test
    void disabledAccountIsImmediatelyRejectedWith403() {
        AccountEntity disabled = account(10L, AccountRole.STALL_STAFF, AccountStatus.DISABLED, 1L, 100L);
        when(accountMapper.selectById(10L)).thenReturn(disabled);

        BizException ex = assertThrows(BizException.class, () -> checker.assertStallAccess(10L, "test-jti", 100L, 1L));
        assertEquals(ErrorCode.ACCOUNT_DISABLED, ex.getErrorCode());
        assertEquals(403, ex.getErrorCode().httpStatus().value());
    }

    @Test
    void stallStaffCanOnlyAccessBoundStallAndRejectedAfterReassignment() {
        AccountEntity staff = account(11L, AccountRole.STALL_STAFF, AccountStatus.ACTIVE, 1L, 202L);
        when(accountMapper.selectById(11L)).thenReturn(staff);

        AccountEntity allowed = checker.assertStallAccess(11L, "test-jti", 202L, 1L);
        assertEquals(11L, allowed.getId());

        // 模拟调岗或跨档口访问原档口 101L -> 实时查库立返 403 DATA_SCOPE_FORBIDDEN
        BizException ex = assertThrows(BizException.class, () -> checker.assertStallAccess(11L, "test-jti", 101L, 1L));
        assertEquals(ErrorCode.DATA_SCOPE_FORBIDDEN, ex.getErrorCode());
    }

    @Test
    void canteenAdminCanAccessOwnCanteenStallsButNotOtherCanteen() {
        AccountEntity admin = account(12L, AccountRole.CANTEEN_ADMIN, AccountStatus.ACTIVE, 2L, null);
        when(accountMapper.selectById(12L)).thenReturn(admin);

        assertEquals(12L, checker.assertStallAccess(12L, "test-jti", 999L, 2L).getId());
        assertEquals(12L, checker.assertCanteenAccess(12L, "test-jti", 2L).getId());

        BizException ex = assertThrows(BizException.class, () -> checker.assertCanteenAccess(12L, "test-jti", 3L));
        assertEquals(ErrorCode.DATA_SCOPE_FORBIDDEN, ex.getErrorCode());
    }

    @Test
    void schoolAdminHasReadAccessAcrossAllCanteensButCannotWriteCanteen() {
        AccountEntity schoolAdmin = account(13L, AccountRole.SCHOOL_ADMIN, AccountStatus.ACTIVE, null, null);
        when(accountMapper.selectById(13L)).thenReturn(schoolAdmin);

        assertEquals(13L, checker.assertCanteenReadAccess(13L, "test-jti", 5L).getId());
        BizException ex = assertThrows(BizException.class, () -> checker.assertCanteenAccess(13L, "test-jti", 5L));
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

    @Test
    void mustChangePasswordBlocksProtectedOperationsWith4031004ButAllowsMeAndChangePassword() {
        AccountEntity firstLogin = account(15L, AccountRole.STALL_STAFF, AccountStatus.ACTIVE, 1L, 100L);
        firstLogin.setMustChangePassword(true);
        UserSessionEntity activeSession = new UserSessionEntity();
        activeSession.setAccountId(15L);
        activeSession.setExpiredAt(LocalDateTime.now(JwtService.APP_ZONE).plusDays(1));
        activeSession.setJti("jti-15");
        when(accountMapper.selectById(15L)).thenReturn(firstLogin);
        when(userSessionMapper.selectOne(any())).thenReturn(activeSession);

        BizException blocked = assertThrows(BizException.class,
                () -> checker.assertStallAccess(15L, "jti-15", 100L, 1L));
        assertEquals(ErrorCode.MUST_CHANGE_PASSWORD, blocked.getErrorCode());
        assertEquals(403, blocked.getErrorCode().httpStatus().value());
        assertEquals(1004, blocked.getErrorCode().code());

        // 仅允许 /auth/me 与 /auth/change-password 入口通过
        assertEquals(15L, checker.requireActiveSessionAllowPasswordChange(15L, "jti-15").getId());

        // 若该首登账号的会话已被吊销，必须优先返回 401 UNAUTHORIZED 而非 403/1004
        activeSession.setRevokedAt(LocalDateTime.now());
        BizException revoked = assertThrows(BizException.class,
                () -> checker.requireActiveSession(15L, "jti-15"));
        assertEquals(ErrorCode.UNAUTHORIZED, revoked.getErrorCode());
    }

    @Test
    void combinedSessionScopeHelpersVerifyBothSessionAndRoleBounds() {
        AccountEntity op = account(16L, AccountRole.OPERATOR, AccountStatus.ACTIVE, null, null);
        UserSessionEntity session = new UserSessionEntity();
        session.setAccountId(16L);
        session.setExpiredAt(LocalDateTime.now(JwtService.APP_ZONE).plusDays(1));
        session.setJti("jti-16");
        when(accountMapper.selectById(16L)).thenReturn(op);
        when(userSessionMapper.selectOne(any())).thenReturn(session);

        assertEquals(16L, checker.assertOperator(16L, "jti-16").getId());
        assertEquals(ErrorCode.FORBIDDEN,
                assertThrows(BizException.class, () -> checker.assertSchoolAdmin(16L, "jti-16")).getErrorCode());
    }

    @Test
    void expiredOrMissingDatabaseExpiryRejectsEvenFirstLoginExceptions() {
        when(accountMapper.selectById(18L)).thenReturn(account(18L, AccountRole.OPERATOR, AccountStatus.ACTIVE, null, null));
        UserSessionEntity expired = new UserSessionEntity();
        when(userSessionMapper.selectOne(any())).thenReturn(expired);
        assertEquals(ErrorCode.UNAUTHORIZED, assertThrows(BizException.class,
                () -> checker.assertOperator(18L, "expired")).getErrorCode());
        expired.setExpiredAt(LocalDateTime.now(JwtService.APP_ZONE).minusSeconds(1));
        assertEquals(ErrorCode.UNAUTHORIZED, assertThrows(BizException.class,
                () -> checker.requireActiveSessionAllowPasswordChange(18L, "expired")).getErrorCode());
    }

    @Test
    void missingAccountOrSessionRejectsEvenPasswordChange() {
        assertEquals(ErrorCode.UNAUTHORIZED, assertThrows(BizException.class,
                () -> checker.requireActiveSessionAllowPasswordChange(71L, "missing")).getErrorCode());
        when(accountMapper.selectById(71L)).thenReturn(account(71L, AccountRole.STUDENT, AccountStatus.ACTIVE, null, null));
        when(userSessionMapper.selectOne(any())).thenReturn(null);
        assertEquals(ErrorCode.UNAUTHORIZED, assertThrows(BizException.class,
                () -> checker.assertOperator(71L, "missing")).getErrorCode());
    }

    @Test
    void staffMustMatchStallAndAnySuppliedCanteen() {
        AccountEntity staff = account(72L, AccountRole.STALL_STAFF, AccountStatus.ACTIVE, 1L, 20L);
        when(accountMapper.selectById(72L)).thenReturn(staff);
        assertEquals(staff, checker.assertStallAccess(72L, "active", 20L, null));
        denied(() -> checker.assertStallAccess(72L, "active", null, 1L));
        denied(() -> checker.assertStallAccess(72L, "active", 20L, 2L));
        denied(() -> checker.assertCanteenReadAccess(72L, "active", 1L));
        staff.setBoundStallId(null);
        denied(() -> checker.assertStallAccess(72L, "active", 20L, 1L));
    }

    @Test
    void canteenReadsAndWritesRequireExplicitMatchingScope() {
        AccountEntity admin = account(73L, AccountRole.CANTEEN_ADMIN, AccountStatus.ACTIVE, 1L, null);
        when(accountMapper.selectById(73L)).thenReturn(admin);
        assertEquals(admin, checker.assertCanteenReadAccess(73L, "active", 1L));
        denied(() -> checker.assertStallAccess(73L, "active", 20L, 2L));
        denied(() -> checker.assertStallAccess(73L, "active", 20L, null));
        denied(() -> checker.assertCanteenReadAccess(73L, "active", 2L));
        denied(() -> checker.assertCanteenReadAccess(73L, "active", null));
        denied(() -> checker.assertCanteenAccess(73L, "active", null));
        admin.setBoundCanteenId(null);
        denied(() -> checker.assertCanteenAccess(73L, "active", 1L));
        denied(() -> checker.assertCanteenReadAccess(73L, "active", 1L));
    }

    @Test
    void schoolRoleAndUnknownRolesCannotInheritWriteAccess() {
        AccountEntity admin = account(74L, AccountRole.SCHOOL_ADMIN, AccountStatus.ACTIVE, 1L, 20L);
        when(accountMapper.selectById(74L)).thenReturn(admin);
        assertEquals(admin, checker.assertSchoolAdmin(74L, "active"));
        for (String role : new String[]{"SCHOOL_ADMIN", "STUDENT", "UNKNOWN", null}) {
            admin.setRole(role);
            denied(() -> checker.assertStallAccess(74L, "active", 20L, 1L));
            denied(() -> checker.assertCanteenAccess(74L, "active", 1L));
            assertEquals(ErrorCode.FORBIDDEN, assertThrows(BizException.class,
                    () -> checker.assertOperator(74L, "active")).getErrorCode());
        }
    }

    private static void denied(org.junit.jupiter.api.function.Executable operation) {
        assertEquals(ErrorCode.DATA_SCOPE_FORBIDDEN, assertThrows(BizException.class, operation).getErrorCode());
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
