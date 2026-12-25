package com.foodview.account.service;

import com.foodview.account.dto.ChangePasswordDTO;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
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
        when(accountMapper.selectOne(any())).thenReturn(null);
        doAnswer(inv -> {
            AccountEntity entity = inv.getArgument(0);
            entity.setId(101L);
            return 1;
        }).when(accountMapper).insert(any(AccountEntity.class));
        when(jwtService.issueToken(101L, AccountRole.STUDENT)).thenReturn(
                new JwtService.IssuedToken(
                        "jwt-token-101",
                        "jti-101",
                        LocalDateTime.of(2026, 12, 25, 12, 0, 0),
                        LocalDateTime.of(2027, 1, 1, 12, 0, 0)
                )
        );

        LoginVO vo = authService.wechatLogin(new WeChatLoginDTO("wx_code_001", "食客小王"));

        assertEquals("jwt-token-101", vo.token());
        assertEquals("2027-01-01 12:00:00", vo.expiresAt());
        assertEquals(101L, vo.account().id());
        assertEquals("STUDENT", vo.account().role());
        assertEquals("食客小王", vo.account().nickname());
        verify(userSessionMapper).insert(any(UserSessionEntity.class));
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
    void internalLoginRejectsWrongPasswordAndDisabledAccount() {
        AccountEntity admin = new AccountEntity();
        admin.setId(20L);
        admin.setAccountType(AccountType.INTERNAL.name());
        admin.setRole(AccountRole.CANTEEN_ADMIN.name());
        admin.setUsername("canteen1_admin");
        admin.setPasswordHash(passwordEncoder.encode("InitPass#2026"));
        admin.setStatus(AccountStatus.DISABLED.name());
        when(accountMapper.selectOne(any())).thenReturn(admin);

        BizException wrongPwd = assertThrows(BizException.class,
                () -> authService.internalLogin(new InternalLoginDTO("canteen1_admin", "wrong")));
        assertEquals(ErrorCode.INVALID_CREDENTIALS, wrongPwd.getErrorCode());

        BizException disabled = assertThrows(BizException.class,
                () -> authService.internalLogin(new InternalLoginDTO("canteen1_admin", "InitPass#2026")));
        assertEquals(ErrorCode.ACCOUNT_DISABLED, disabled.getErrorCode());
    }

    @Test
    void wechatLoginHandlesConcurrentFirstLoginIdempotently() {
        AccountEntity existing = new AccountEntity();
        existing.setId(102L);
        existing.setAccountType(AccountType.STUDENT.name());
        existing.setRole(AccountRole.STUDENT.name());
        existing.setWechatOpenid("openid_race");
        existing.setNickname("食见同学_race");
        existing.setStatus(AccountStatus.ACTIVE.name());

        when(weChatAuthClient.exchangeOpenid("wx_race")).thenReturn("openid_race");
        when(accountMapper.selectOne(any())).thenReturn(null, existing);
        when(accountMapper.insert(any(AccountEntity.class))).thenThrow(new DuplicateKeyException("dup openid"));
        when(jwtService.issueToken(102L, AccountRole.STUDENT)).thenReturn(
                new JwtService.IssuedToken(
                        "jwt-token-102",
                        "jti-102",
                        LocalDateTime.of(2026, 12, 25, 12, 0, 0),
                        LocalDateTime.of(2027, 1, 1, 12, 0, 0)
                )
        );

        LoginVO vo = authService.wechatLogin(new WeChatLoginDTO("wx_race", null));
        assertEquals(102L, vo.account().id());
        assertEquals("jwt-token-102", vo.token());
    }

    @Test
    void changePasswordUpdatesBcryptHashAndClearsMustChangeFlag() {
        AccountEntity staff = new AccountEntity();
        staff.setId(30L);
        staff.setAccountType(AccountType.INTERNAL.name());
        staff.setRole(AccountRole.STALL_STAFF.name());
        staff.setPasswordHash(passwordEncoder.encode("OldPass#123"));
        staff.setMustChangePassword(true);
        staff.setStatus(AccountStatus.ACTIVE.name());
        when(dataScopeChecker.requireActiveSession(30L, "jti-30")).thenReturn(staff);

        authService.changePassword(30L, "jti-30", new ChangePasswordDTO("OldPass#123", "NewPass#456"));

        assertFalse(staff.getMustChangePassword());
        assertTrue(passwordEncoder.matches("NewPass#456", staff.getPasswordHash()));
        verify(accountMapper).updateById(staff);
    }
}
