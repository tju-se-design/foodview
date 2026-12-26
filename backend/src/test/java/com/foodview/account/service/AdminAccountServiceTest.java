package com.foodview.account.service;

import com.foodview.account.dto.CreateInternalAccountDTO;
import com.foodview.account.dto.UpdateAccountStatusDTO;
import com.foodview.account.entity.AccountEntity;
import com.foodview.account.enums.AccountRole;
import com.foodview.account.enums.AccountStatus;
import com.foodview.account.enums.AccountType;
import com.foodview.account.mapper.AccountMapper;
import com.foodview.account.mapper.UserSessionMapper;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.account.vo.AccountVO;
import com.foodview.account.vo.CreatedAccountVO;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
        service = new AdminAccountService(accountMapper, userSessionMapper, new BCryptPasswordEncoder(),
                dataScopeChecker, mock(com.foodview.shop.service.ShopScopeService.class));
    }

    @Test
    void validatesRoleAndScopeForAllFiveRolesPerUc602Alt1a() {
        // STUDENT 不可在此分配
        assertEquals(ErrorCode.INVALID_PARAM, assertThrows(BizException.class, () -> service.createInternalAccount(1L, "jti-op",
                new CreateInternalAccountDTO("stu_1", AccountRole.STUDENT, "学生", null, null))).getErrorCode());

        // STALL_STAFF 缺档口或缺食堂
        assertEquals(ErrorCode.INVALID_PARAM, assertThrows(BizException.class, () -> service.createInternalAccount(1L, "jti-op",
                new CreateInternalAccountDTO("stall_bad1", AccountRole.STALL_STAFF, "缺档口", 1L, null))).getErrorCode());
        assertEquals(ErrorCode.INVALID_PARAM, assertThrows(BizException.class, () -> service.createInternalAccount(1L, "jti-op",
                new CreateInternalAccountDTO("stall_bad2", AccountRole.STALL_STAFF, "缺食堂", null, 8L))).getErrorCode());

        // CANTEEN_ADMIN 缺食堂或误绑档口
        assertEquals(ErrorCode.INVALID_PARAM, assertThrows(BizException.class, () -> service.createInternalAccount(1L, "jti-op",
                new CreateInternalAccountDTO("ca_bad1", AccountRole.CANTEEN_ADMIN, "缺食堂", null, null))).getErrorCode());
        assertEquals(ErrorCode.INVALID_PARAM, assertThrows(BizException.class, () -> service.createInternalAccount(1L, "jti-op",
                new CreateInternalAccountDTO("ca_bad2", AccountRole.CANTEEN_ADMIN, "误绑档口", 1L, 8L))).getErrorCode());

        // SCHOOL_ADMIN / OPERATOR 不可绑定食堂或档口
        assertEquals(ErrorCode.INVALID_PARAM, assertThrows(BizException.class, () -> service.createInternalAccount(1L, "jti-op",
                new CreateInternalAccountDTO("sa_bad1", AccountRole.SCHOOL_ADMIN, "校方", 1L, null))).getErrorCode());
        assertEquals(ErrorCode.INVALID_PARAM, assertThrows(BizException.class, () -> service.createInternalAccount(1L, "jti-op",
                new CreateInternalAccountDTO("op_bad1", AccountRole.OPERATOR, "运营", null, 8L))).getErrorCode());
    }

    @Test
    void createsValidInternalAccountsAcrossRolesWithBcryptAndMustChangePassword() {
        when(accountMapper.selectCount(any())).thenReturn(0L);
        doAnswer(inv -> {
            AccountEntity e = inv.getArgument(0);
            e.setId(55L);
            return 1;
        }).when(accountMapper).insert(any(AccountEntity.class));

        CreatedAccountVO created = service.createInternalAccount(1L, "jti-op",
                new CreateInternalAccountDTO("stall_ok", AccountRole.STALL_STAFF, "二楼砂锅窗口", 1L, 8L));
        AccountVO stall = created.account();
        var saved = org.mockito.ArgumentCaptor.forClass(AccountEntity.class);
        verify(accountMapper).insert(saved.capture());
        assertTrue(new BCryptPasswordEncoder().matches(created.initialPassword(), saved.getValue().getPasswordHash()));
        assertTrue(created.initialPassword().length() >= 16);
        assertEquals(55L, stall.id());
        assertEquals("STALL_STAFF", stall.role());
        assertTrue(stall.mustChangePassword());

        AccountVO canteen = service.createInternalAccount(1L, "jti-op",
                new CreateInternalAccountDTO("canteen_ok", AccountRole.CANTEEN_ADMIN, "一食堂管理", 1L, null)).account();
        assertEquals("CANTEEN_ADMIN", canteen.role());

        AccountVO school = service.createInternalAccount(1L, "jti-op",
                new CreateInternalAccountDTO("school_ok", AccountRole.SCHOOL_ADMIN, "校方督办", null, null)).account();
        assertEquals("SCHOOL_ADMIN", school.role());
    }

    @Test
    void rejectsDuplicateUsernameOnCountOrConcurrentInsertWith409Conflict() {
        when(accountMapper.selectCount(any())).thenReturn(1L);
        CreateInternalAccountDTO dto = new CreateInternalAccountDTO(
                "dup_admin", AccountRole.CANTEEN_ADMIN, "重复管理员", 1L, null
        );
        BizException ex = assertThrows(BizException.class, () -> service.createInternalAccount(1L, "jti-op", dto));
        assertEquals(ErrorCode.USERNAME_ALREADY_EXISTS, ex.getErrorCode());
        assertEquals(409, ex.getErrorCode().httpStatus().value());

        when(accountMapper.selectCount(any())).thenReturn(0L);
        when(accountMapper.insert(any(AccountEntity.class))).thenThrow(new DuplicateKeyException("dup"));
        assertEquals(ErrorCode.USERNAME_ALREADY_EXISTS,
                assertThrows(BizException.class, () -> service.createInternalAccount(1L, "jti-op", dto)).getErrorCode());
    }

    @Test
    void updateAccountStatusRejectsMissingStudentAndSelfDisable() {
        when(accountMapper.selectOne(any())).thenReturn(null);
        assertEquals(ErrorCode.NOT_FOUND, assertThrows(BizException.class,
                () -> service.updateAccountStatus(1L, "jti-op", 999L, new UpdateAccountStatusDTO(AccountStatus.DISABLED))).getErrorCode());

        // 学生账号不可通过内部账号管理入口启停（P1-REVIEW §2.1）
        AccountEntity student = new AccountEntity();
        student.setId(88L);
        student.setAccountType(AccountType.STUDENT.name());
        student.setRole(AccountRole.STUDENT.name());
        student.setStatus(AccountStatus.ACTIVE.name());
        when(accountMapper.selectOne(any())).thenReturn(student);
        BizException stuEx = assertThrows(BizException.class,
                () -> service.updateAccountStatus(1L, "jti-op", 88L, new UpdateAccountStatusDTO(AccountStatus.DISABLED)));
        assertEquals(ErrorCode.INVALID_PARAM, stuEx.getErrorCode());
        verify(accountMapper, never()).update(any(), any());
        verify(userSessionMapper, never()).update(any(), any());

        // 不能停用自己
        AccountEntity self = new AccountEntity();
        self.setId(1L);
        self.setAccountType(AccountType.INTERNAL.name());
        self.setRole(AccountRole.OPERATOR.name());
        self.setStatus(AccountStatus.ACTIVE.name());
        when(accountMapper.selectOne(any())).thenReturn(self);
        assertEquals(ErrorCode.INVALID_PARAM, assertThrows(BizException.class,
                () -> service.updateAccountStatus(1L, "jti-op", 1L, new UpdateAccountStatusDTO(AccountStatus.DISABLED))).getErrorCode());
    }

    @Test
    void disablingInternalAccountUpdatesStatusColumnAndRevokesSessionsWhileReEnableKeepsSessionsUntouched() {
        AccountEntity target = new AccountEntity();
        target.setId(60L);
        target.setAccountType(AccountType.INTERNAL.name());
        target.setRole(AccountRole.STALL_STAFF.name());
        target.setStatus(AccountStatus.ACTIVE.name());
        when(accountMapper.selectOne(any())).thenReturn(target);

        AccountVO disabled = service.updateAccountStatus(1L, "jti-op", 60L, new UpdateAccountStatusDTO(AccountStatus.DISABLED));
        assertEquals("DISABLED", disabled.status());
        verify(accountMapper).update(isNull(), any());
        verify(accountMapper, never()).updateById(any(AccountEntity.class));
        verify(userSessionMapper).update(isNull(), any());

        // 重新启用不再写 user_session
        AccountVO enabled = service.updateAccountStatus(1L, "jti-op", 60L, new UpdateAccountStatusDTO(AccountStatus.ACTIVE));
        assertEquals("ACTIVE", enabled.status());
        verify(userSessionMapper).update(isNull(), any());
    }
}
