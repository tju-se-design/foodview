package com.foodview.account.service;

import com.foodview.account.dto.ChangePasswordDTO;
import com.foodview.account.dto.DevLoginDTO;
import com.foodview.account.dto.InternalLoginDTO;
import com.foodview.account.dto.WeChatLoginDTO;
import com.foodview.account.entity.AccountEntity;
import com.foodview.account.entity.UserSessionEntity;
import com.foodview.account.enums.AccountRole;
import com.foodview.account.enums.AccountStatus;
import com.foodview.account.enums.AccountType;
import com.foodview.account.mapper.AccountMapper;
import com.foodview.account.mapper.UserSessionMapper;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.account.security.JwtService;
import com.foodview.account.vo.AccountVO;
import com.foodview.account.vo.LoginVO;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTest {

    private AccountMapper accountMapper;
    private UserSessionMapper userSessionMapper;
    private WeChatAuthClient weChatAuthClient;
    private JwtService jwtService;
    private PasswordEncoder passwordEncoder;
    private DataScopeChecker dataScopeChecker;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        accountMapper = mock(AccountMapper.class);
        userSessionMapper = mock(UserSessionMapper.class);
        weChatAuthClient = mock(WeChatAuthClient.class);
        jwtService = mock(JwtService.class);
        passwordEncoder = new BCryptPasswordEncoder();
        dataScopeChecker = mock(DataScopeChecker.class);
        authService = new AuthService(
                accountMapper, userSessionMapper, weChatAuthClient, jwtService, passwordEncoder, dataScopeChecker
        );
    }

    @Test
    void wechatLoginCreatesNewStudentAccountAndRecordsSession() {
        when(weChatAuthClient.exchangeOpenid("wx_code_001")).thenReturn("openid_abc123");
        AccountEntity createdRef = new AccountEntity();
        createdRef.setId(101L);
        createdRef.setAccountType(AccountType.STUDENT.name());
        createdRef.setRole(AccountRole.STUDENT.name());
        createdRef.setNickname("食客小王");
        createdRef.setStatus(AccountStatus.ACTIVE.name());

        when(accountMapper.selectOne(any())).thenReturn(null, createdRef);
        doAnswer(inv -> {
            AccountEntity entity = inv.getArgument(0);
            entity.setId(101L);
            return 1;
        }).when(accountMapper).insert(any(AccountEntity.class));
        stubIssueToken(101L, AccountRole.STUDENT, "jwt-token-101");

        LoginVO vo = authService.wechatLogin(new WeChatLoginDTO("wx_code_001", "食客小王"));

        assertEquals("jwt-token-101", vo.token());
        assertEquals("2027-01-01 12:00:00", vo.expiresAt());
        assertEquals(101L, vo.account().id());
        assertEquals("STUDENT", vo.account().role());
        assertEquals("食客小王", vo.account().nickname());
        verify(userSessionMapper).insert(any(UserSessionEntity.class));
    }

    @Test
    void wechatLoginUpdatesNicknameForExistingActiveStudentAndFallbackNicknameForShortOpenid() {
        AccountEntity existing = new AccountEntity();
        existing.setId(105L);
        existing.setAccountType(AccountType.STUDENT.name());
        existing.setRole(AccountRole.STUDENT.name());
        existing.setWechatOpenid("open1234");
        existing.setNickname("旧昵称");
        existing.setStatus(AccountStatus.ACTIVE.name());
        when(weChatAuthClient.exchangeOpenid("wx_exist")).thenReturn("open1234");
        when(accountMapper.selectOne(any())).thenReturn(existing);
        stubIssueToken(105L, AccountRole.STUDENT, "jwt-105");

        LoginVO updated = authService.wechatLogin(new WeChatLoginDTO("wx_exist", "新昵称"));
        assertEquals("新昵称", updated.account().nickname());
        verify(accountMapper).update(isNull(), any());

        // 昵称相同或空白时不触发多余更新
        authService.wechatLogin(new WeChatLoginDTO("wx_exist", "   "));

        // 首次登录且昵称为空、openid 短于 4 位
        AccountEntity shortAcc = new AccountEntity();
        shortAcc.setId(106L);
        shortAcc.setAccountType(AccountType.STUDENT.name());
        shortAcc.setRole(AccountRole.STUDENT.name());
        shortAcc.setNickname("食见同学_abc");
        shortAcc.setStatus(AccountStatus.ACTIVE.name());
        when(weChatAuthClient.exchangeOpenid("wx_short")).thenReturn("abc");
        when(accountMapper.selectOne(any())).thenReturn(null, shortAcc);
        doAnswer(inv -> {
            AccountEntity e = inv.getArgument(0);
            e.setId(106L);
            return 1;
        }).when(accountMapper).insert(any(AccountEntity.class));
        stubIssueToken(106L, AccountRole.STUDENT, "jwt-106");
        LoginVO fallback = authService.wechatLogin(new WeChatLoginDTO("wx_short", null));
        assertEquals("食见同学_abc", fallback.account().nickname());
    }

    @Test
    void wechatLoginHandlesConcurrentFirstLoginIdempotentlyAndPropagatesUnresolvableDup() {
        AccountEntity existing = new AccountEntity();
        existing.setId(102L);
        existing.setAccountType(AccountType.STUDENT.name());
        existing.setRole(AccountRole.STUDENT.name());
        existing.setWechatOpenid("openid_race");
        existing.setNickname("食见同学_race");
        existing.setStatus(AccountStatus.ACTIVE.name());

        when(weChatAuthClient.exchangeOpenid("wx_race")).thenReturn("openid_race");
        when(accountMapper.selectOne(any())).thenReturn(null, existing, existing);
        when(accountMapper.insert(any(AccountEntity.class))).thenThrow(new DuplicateKeyException("dup openid"));
        stubIssueToken(102L, AccountRole.STUDENT, "jwt-token-102");

        LoginVO vo = authService.wechatLogin(new WeChatLoginDTO("wx_race", null));
        assertEquals(102L, vo.account().id());

        // 回查仍为空时抛出原 DuplicateKeyException
        when(accountMapper.selectOne(any())).thenReturn(null, (AccountEntity) null);
        assertThrows(DuplicateKeyException.class, () -> authService.wechatLogin(new WeChatLoginDTO("wx_race", null)));
    }

    @Test
    void wechatLoginPropagatesWechatServiceFailureForVisitorFallback() {
        when(weChatAuthClient.exchangeOpenid("bad_code"))
                .thenThrow(new BizException(ErrorCode.WECHAT_LOGIN_FAILED, "登录暂不可用"));

        BizException ex = assertThrows(BizException.class,
                () -> authService.wechatLogin(new WeChatLoginDTO("bad_code", null)));
        assertEquals(ErrorCode.WECHAT_LOGIN_FAILED, ex.getErrorCode());
    }

    @Test
    void internalLoginHandlesMissingUserNullPasswordWrongPasswordDisabledLockRaceAndSuccess() {
        when(accountMapper.selectOne(any())).thenReturn(null);
        assertEquals(ErrorCode.INVALID_CREDENTIALS,
                assertThrows(BizException.class,
                        () -> authService.internalLogin(new InternalLoginDTO("ghost", "Pass#1234"))).getErrorCode());

        AccountEntity noPwd = new AccountEntity();
        noPwd.setId(19L);
        noPwd.setPasswordHash(null);
        when(accountMapper.selectOne(any())).thenReturn(noPwd);
        assertEquals(ErrorCode.INVALID_CREDENTIALS,
                assertThrows(BizException.class,
                        () -> authService.internalLogin(new InternalLoginDTO("nopwd", "Pass#1234"))).getErrorCode());

        AccountEntity admin = new AccountEntity();
        admin.setId(20L);
        admin.setAccountType(AccountType.INTERNAL.name());
        admin.setRole(AccountRole.CANTEEN_ADMIN.name());
        admin.setUsername("canteen1_admin");
        admin.setPasswordHash(passwordEncoder.encode("InitPass#2026"));
        admin.setStatus(AccountStatus.DISABLED.name());
        when(accountMapper.selectOne(any())).thenReturn(admin);

        assertEquals(ErrorCode.INVALID_CREDENTIALS,
                assertThrows(BizException.class,
                        () -> authService.internalLogin(new InternalLoginDTO("canteen1_admin", "wrong"))).getErrorCode());
        assertEquals(ErrorCode.ACCOUNT_DISABLED,
                assertThrows(BizException.class,
                        () -> authService.internalLogin(new InternalLoginDTO("canteen1_admin", "InitPass#2026"))).getErrorCode());

        // 并发停用：初次查询 ACTIVE，行锁重查已 DISABLED -> 拒绝签发会话
        AccountEntity activeSnapshot = new AccountEntity();
        activeSnapshot.setId(20L);
        activeSnapshot.setAccountType(AccountType.INTERNAL.name());
        activeSnapshot.setRole(AccountRole.CANTEEN_ADMIN.name());
        activeSnapshot.setUsername("canteen1_admin");
        activeSnapshot.setPasswordHash(admin.getPasswordHash());
        activeSnapshot.setStatus(AccountStatus.ACTIVE.name());
        when(accountMapper.selectOne(any())).thenReturn(activeSnapshot, admin);
        assertEquals(ErrorCode.ACCOUNT_DISABLED,
                assertThrows(BizException.class,
                        () -> authService.internalLogin(new InternalLoginDTO("canteen1_admin", "InitPass#2026"))).getErrorCode());
        // 并发改密：初次校验旧密码通过，取得行锁时密码摘要已被改为新密码 -> 复核失败返回 401/1002 且不签发会话
        AccountEntity changedPwdLocked = new AccountEntity();
        changedPwdLocked.setId(20L);
        changedPwdLocked.setAccountType(AccountType.INTERNAL.name());
        changedPwdLocked.setRole(AccountRole.CANTEEN_ADMIN.name());
        changedPwdLocked.setUsername("canteen1_admin");
        changedPwdLocked.setPasswordHash(passwordEncoder.encode("NewPass#2027"));
        changedPwdLocked.setStatus(AccountStatus.ACTIVE.name());
        when(accountMapper.selectOne(any())).thenReturn(activeSnapshot, changedPwdLocked);
        assertEquals(ErrorCode.INVALID_CREDENTIALS,
                assertThrows(BizException.class,
                        () -> authService.internalLogin(new InternalLoginDTO("canteen1_admin", "InitPass#2026"))).getErrorCode());

        // 并发摘要被置空同样拒绝签发
        AccountEntity clearedPwdLocked = new AccountEntity();
        clearedPwdLocked.setId(20L);
        clearedPwdLocked.setAccountType(AccountType.INTERNAL.name());
        clearedPwdLocked.setRole(AccountRole.CANTEEN_ADMIN.name());
        clearedPwdLocked.setUsername("canteen1_admin");
        clearedPwdLocked.setPasswordHash(null);
        clearedPwdLocked.setStatus(AccountStatus.ACTIVE.name());
        when(accountMapper.selectOne(any())).thenReturn(activeSnapshot, clearedPwdLocked);
        assertEquals(ErrorCode.INVALID_CREDENTIALS,
                assertThrows(BizException.class,
                        () -> authService.internalLogin(new InternalLoginDTO("canteen1_admin", "InitPass#2026"))).getErrorCode());

        verify(userSessionMapper, never()).insert(any(UserSessionEntity.class));

        // 锁内摘要刷新为同明文的新盐值哈希 -> 复核通过并签发会话
        AccountEntity rehashedSamePwdLocked = new AccountEntity();
        rehashedSamePwdLocked.setId(20L);
        rehashedSamePwdLocked.setAccountType(AccountType.INTERNAL.name());
        rehashedSamePwdLocked.setRole(AccountRole.CANTEEN_ADMIN.name());
        rehashedSamePwdLocked.setUsername("canteen1_admin");
        rehashedSamePwdLocked.setPasswordHash(passwordEncoder.encode("InitPass#2026"));
        rehashedSamePwdLocked.setStatus(AccountStatus.ACTIVE.name());
        when(accountMapper.selectOne(any())).thenReturn(activeSnapshot, rehashedSamePwdLocked);
        stubIssueToken(20L, AccountRole.CANTEEN_ADMIN, "jwt-admin-rehash");
        assertEquals("jwt-admin-rehash",
                authService.internalLogin(new InternalLoginDTO("canteen1_admin", "InitPass#2026")).token());

        // 正常登录
        when(accountMapper.selectOne(any())).thenReturn(activeSnapshot, activeSnapshot);
        stubIssueToken(20L, AccountRole.CANTEEN_ADMIN, "jwt-admin-20");
        LoginVO ok = authService.internalLogin(new InternalLoginDTO("canteen1_admin", "InitPass#2026"));
        assertEquals("jwt-admin-20", ok.token());
        authService.internalLogin(new InternalLoginDTO("canteen1_admin", "InitPass#2026",
                InternalLoginDTO.ClientType.MP_WEIXIN));
        verify(userSessionMapper).insert(org.mockito.ArgumentMatchers.argThat(
                (UserSessionEntity saved) -> "MP_WEIXIN".equals(saved.getClientType())));
    }

    @Test
    void devLoginSupportsStudentAndInternalSeedsAndRejectsUnknownKey() {
        BizException unknown = assertThrows(BizException.class,
                () -> authService.devLogin(new DevLoginDTO("not_a_seed")));
        assertEquals(ErrorCode.INVALID_PARAM, unknown.getErrorCode());

        AccountEntity devStu = new AccountEntity();
        devStu.setId(201L);
        devStu.setAccountType(AccountType.STUDENT.name());
        devStu.setRole(AccountRole.STUDENT.name());
        devStu.setStatus(AccountStatus.ACTIVE.name());

        when(accountMapper.selectOne(any())).thenReturn(null, devStu);
        doAnswer(inv -> {
            AccountEntity e = inv.getArgument(0);
            e.setId(201L);
            return 1;
        }).when(accountMapper).insert(any(AccountEntity.class));
        stubIssueToken(201L, AccountRole.STUDENT, "jwt-dev-student");
        assertEquals(201L, authService.devLogin(new DevLoginDTO("student_demo")).account().id());

        AccountEntity devOp = new AccountEntity();
        devOp.setId(202L);
        devOp.setAccountType(AccountType.INTERNAL.name());
        devOp.setRole(AccountRole.OPERATOR.name());
        devOp.setStatus(AccountStatus.ACTIVE.name());

        when(accountMapper.selectOne(any())).thenReturn(null, devOp);
        doAnswer(inv -> {
            AccountEntity e = inv.getArgument(0);
            e.setId(202L);
            return 1;
        }).when(accountMapper).insert(any(AccountEntity.class));
        stubIssueToken(202L, AccountRole.OPERATOR, "jwt-dev-op");
        assertEquals("OPERATOR", authService.devLogin(new DevLoginDTO("operator_demo")).account().role());

        // 学生演示账号并发重入兜底
        when(accountMapper.selectOne(any())).thenReturn(null, devStu, devStu);
        when(accountMapper.insert(any(AccountEntity.class))).thenThrow(new DuplicateKeyException("dup"));
        assertEquals(201L, authService.devLogin(new DevLoginDTO("student_demo")).account().id());

        // 内部演示账号并发重入兜底
        when(accountMapper.selectOne(any())).thenReturn(null, devOp, devOp);
        assertEquals(202L, authService.devLogin(new DevLoginDTO("operator_demo")).account().id());
    }

    @Test
    void getCurrentAccountAndChangePasswordCoverAllBranches() {
        AccountEntity student = new AccountEntity();
        student.setId(29L);
        student.setAccountType(AccountType.STUDENT.name());
        student.setRole(AccountRole.STUDENT.name());
        student.setNickname("学生");
        student.setStatus(AccountStatus.ACTIVE.name());
        when(dataScopeChecker.requireActiveSessionAllowPasswordChange(29L, "jti-29")).thenReturn(student);
        when(accountMapper.selectOne(any())).thenReturn(student);

        AccountVO me = authService.getCurrentAccount(29L, "jti-29");
        assertEquals("学生", me.nickname());

        // 学生账号不支持改密
        assertEquals(ErrorCode.FORBIDDEN,
                assertThrows(BizException.class,
                        () -> authService.changePassword(29L, "jti-29", new ChangePasswordDTO("Old#1234", "New#5678"))).getErrorCode());

        // 行锁未找到账号 -> UNAUTHORIZED
        when(accountMapper.selectOne(any())).thenReturn(null);
        assertEquals(ErrorCode.UNAUTHORIZED,
                assertThrows(BizException.class,
                        () -> authService.changePassword(29L, "jti-29", new ChangePasswordDTO("Old#1234", "New#5678"))).getErrorCode());

        AccountEntity staff = new AccountEntity();
        staff.setId(30L);
        staff.setAccountType(AccountType.INTERNAL.name());
        staff.setRole(AccountRole.STALL_STAFF.name());
        staff.setPasswordHash(passwordEncoder.encode("OldPass#123"));
        staff.setMustChangePassword(true);
        staff.setStatus(AccountStatus.ACTIVE.name());
        when(dataScopeChecker.requireActiveSessionAllowPasswordChange(30L, "jti-30")).thenReturn(staff);
        when(accountMapper.selectOne(any())).thenReturn(staff);

        // 原密码错误 -> 401/1002
        assertEquals(ErrorCode.INVALID_CREDENTIALS,
                assertThrows(BizException.class,
                        () -> authService.changePassword(30L, "jti-30", new ChangePasswordDTO("Wrong#123", "NewPass#456"))).getErrorCode());

        // 新旧密码一致 -> 400
        assertEquals(ErrorCode.INVALID_PARAM,
                assertThrows(BizException.class,
                        () -> authService.changePassword(30L, "jti-30", new ChangePasswordDTO("OldPass#123", "OldPass#123"))).getErrorCode());

        // 并发停用导致条件更新返回 0 -> ACCOUNT_DISABLED
        when(accountMapper.update(isNull(), any())).thenReturn(0);
        assertEquals(ErrorCode.ACCOUNT_DISABLED,
                assertThrows(BizException.class,
                        () -> authService.changePassword(30L, "jti-30", new ChangePasswordDTO("OldPass#123", "NewPass#456"))).getErrorCode());

        // 正常改密（定向 UpdateWrapper，不调 updateById）
        when(accountMapper.update(isNull(), any())).thenReturn(1);
        authService.changePassword(30L, "jti-30", new ChangePasswordDTO("OldPass#123", "NewPass#456"));
        verify(accountMapper, never()).updateById(any(AccountEntity.class));
    }

    private void stubIssueToken(Long accountId, AccountRole role, String token) {
        when(jwtService.issueToken(accountId, role)).thenReturn(
                new JwtService.IssuedToken(
                        token,
                        "jti-" + accountId,
                        LocalDateTime.of(2026, 12, 25, 12, 0, 0),
                        LocalDateTime.of(2027, 1, 1, 12, 0, 0)
                )
        );
    }
}
