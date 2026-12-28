package com.foodview.account.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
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
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

@Service
public class AuthService {

    private static final Map<String, DevAccountSeed> DEV_SEEDS = Map.of(
            "student_demo", new DevAccountSeed(AccountType.STUDENT, AccountRole.STUDENT, "食客同学", null, null),
            "stall_demo", new DevAccountSeed(AccountType.INTERNAL, AccountRole.STALL_STAFF, "一食堂1号档员工", 1L, 1L),
            "canteen_admin_demo", new DevAccountSeed(AccountType.INTERNAL, AccountRole.CANTEEN_ADMIN, "一食堂管理员", 1L, null),
            "school_admin_demo", new DevAccountSeed(AccountType.INTERNAL, AccountRole.SCHOOL_ADMIN, "校方督办管理员", null, null),
            "operator_demo", new DevAccountSeed(AccountType.INTERNAL, AccountRole.OPERATOR, "平台运营", null, null)
    );

    private final AccountMapper accountMapper;
    private final UserSessionMapper userSessionMapper;
    private final WeChatAuthClient weChatAuthClient;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;
    private final DataScopeChecker dataScopeChecker;

    public AuthService(
            AccountMapper accountMapper,
            UserSessionMapper userSessionMapper,
            WeChatAuthClient weChatAuthClient,
            JwtService jwtService,
            PasswordEncoder passwordEncoder,
            DataScopeChecker dataScopeChecker
    ) {
        this.accountMapper = accountMapper;
        this.userSessionMapper = userSessionMapper;
        this.weChatAuthClient = weChatAuthClient;
        this.jwtService = jwtService;
        this.passwordEncoder = passwordEncoder;
        this.dataScopeChecker = dataScopeChecker;
    }

    @Transactional(rollbackFor = Exception.class)
    public LoginVO wechatLogin(WeChatLoginDTO dto) {
        String openid = weChatAuthClient.exchangeOpenid(dto.code());
        AccountEntity account = accountMapper.selectOne(
                new LambdaQueryWrapper<AccountEntity>()
                        .eq(AccountEntity::getWechatOpenid, openid)
                        .last("LIMIT 1")
        );
        if (account == null) {
            AccountEntity created = new AccountEntity();
            created.setAccountType(AccountType.STUDENT.name());
            created.setRole(AccountRole.STUDENT.name());
            created.setWechatOpenid(openid);
            created.setNickname(resolveNickname(dto.nickname(), openid));
            created.setMustChangePassword(false);
            created.setStatus(AccountStatus.ACTIVE.name());
            try {
                accountMapper.insert(created);
                account = created;
            } catch (DuplicateKeyException ex) {
                // MySQL InnoDB REPEATABLE READ 下必须使用当前读（FOR UPDATE）才能看到并发事务刚提交的账号行
                account = accountMapper.selectOne(
                        new LambdaQueryWrapper<AccountEntity>()
                                .eq(AccountEntity::getWechatOpenid, openid)
                                .last("LIMIT 1 FOR UPDATE")
                );
                if (account == null) {
                    throw ex;
                }
                assertAccountActive(account);
            }
        } else {
            assertAccountActive(account);
            if (dto.nickname() != null && !dto.nickname().isBlank() && !dto.nickname().equals(account.getNickname())) {
                String trimmed = dto.nickname().trim();
                accountMapper.update(
                        null,
                        new UpdateWrapper<AccountEntity>()
                                .eq("id", account.getId())
                                .eq("status", AccountStatus.ACTIVE.name())
                                .set("nickname", trimmed)
                );
                account.setNickname(trimmed);
            }
        }
        return issueAndRecordSession(account, "MP_WEIXIN");
    }

    @Transactional(rollbackFor = Exception.class)
    public LoginVO internalLogin(InternalLoginDTO dto) {
        AccountEntity account = accountMapper.selectOne(
                new LambdaQueryWrapper<AccountEntity>()
                        .eq(AccountEntity::getUsername, dto.username().trim())
                        .last("LIMIT 1")
        );
        if (account == null || account.getPasswordHash() == null
                || !passwordEncoder.matches(dto.password(), account.getPasswordHash())) {
            throw new BizException(ErrorCode.INVALID_CREDENTIALS);
        }
        assertAccountActive(account);
        return issueAndRecordSession(account, dto.clientType().name(), account.getPasswordHash(), dto.password());
    }

    @Transactional(rollbackFor = Exception.class)
    public LoginVO devLogin(DevLoginDTO dto) {
        String key = dto.mockAccountKey().trim();
        DevAccountSeed seed = DEV_SEEDS.get(key);
        if (seed == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "未知的测试账号标识: " + key);
        }
        AccountEntity account;
        if (seed.accountType() == AccountType.STUDENT) {
            String openid = "dev_mock_" + key;
            account = accountMapper.selectOne(
                    new LambdaQueryWrapper<AccountEntity>()
                            .eq(AccountEntity::getWechatOpenid, openid)
                            .last("LIMIT 1")
            );
            if (account == null) {
                AccountEntity created = new AccountEntity();
                created.setAccountType(AccountType.STUDENT.name());
                created.setRole(AccountRole.STUDENT.name());
                created.setWechatOpenid(openid);
                created.setNickname(seed.nickname());
                created.setMustChangePassword(false);
                created.setStatus(AccountStatus.ACTIVE.name());
                try {
                    accountMapper.insert(created);
                    account = created;
                } catch (DuplicateKeyException ex) {
                    account = accountMapper.selectOne(
                            new LambdaQueryWrapper<AccountEntity>()
                                    .eq(AccountEntity::getWechatOpenid, openid)
                                    .last("LIMIT 1 FOR UPDATE")
                    );
                    if (account == null) {
                        throw ex;
                    }
                }
            }
        } else {
            account = accountMapper.selectOne(
                    new LambdaQueryWrapper<AccountEntity>()
                            .eq(AccountEntity::getUsername, key)
                            .last("LIMIT 1")
            );
            if (account == null) {
                AccountEntity created = new AccountEntity();
                created.setAccountType(AccountType.INTERNAL.name());
                created.setRole(seed.role().name());
                created.setUsername(key);
                created.setPasswordHash(passwordEncoder.encode("DevPass#2026"));
                created.setNickname(seed.nickname());
                created.setBoundCanteenId(seed.boundCanteenId());
                created.setBoundStallId(seed.boundStallId());
                created.setMustChangePassword(false);
                created.setStatus(AccountStatus.ACTIVE.name());
                try {
                    accountMapper.insert(created);
                    account = created;
                } catch (DuplicateKeyException ex) {
                    account = accountMapper.selectOne(
                            new LambdaQueryWrapper<AccountEntity>()
                                    .eq(AccountEntity::getUsername, key)
                                    .last("LIMIT 1 FOR UPDATE")
                    );
                    if (account == null) {
                        throw ex;
                    }
                }
            }
        }
        assertAccountActive(account);
        return issueAndRecordSession(account, "H5");
    }

    public AccountVO getCurrentAccount(Long accountId, String jti) {
        AccountEntity account = dataScopeChecker.requireActiveSessionAllowPasswordChange(accountId, jti);
        return AccountVO.from(account);
    }

    @Transactional(rollbackFor = Exception.class)
    public void changePassword(Long accountId, String jti, ChangePasswordDTO dto) {
        dataScopeChecker.requireActiveSessionAllowPasswordChange(accountId, jti);
        // 行锁串行化同账号的改密与停用事务，杜绝并发覆盖
        AccountEntity account = lockAccountById(accountId);
        if (account == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        assertAccountActive(account);
        if (!AccountType.INTERNAL.name().equals(account.getAccountType())) {
            throw new BizException(ErrorCode.FORBIDDEN, "仅内部账号支持修改密码");
        }
        if (account.getPasswordHash() == null || !passwordEncoder.matches(dto.oldPassword(), account.getPasswordHash())) {
            throw new BizException(ErrorCode.INVALID_CREDENTIALS, "原密码不正确");
        }
        if (dto.oldPassword().equals(dto.newPassword())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "新密码不能与原密码相同");
        }
        String newHash = passwordEncoder.encode(dto.newPassword());
        int updated = accountMapper.update(
                null,
                new UpdateWrapper<AccountEntity>()
                        .eq("id", accountId)
                        .eq("status", AccountStatus.ACTIVE.name())
                        .set("password_hash", newHash)
                        .set("must_change_password", false)
        );
        if (updated <= 0) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        }
    }

    private void assertAccountActive(AccountEntity account) {
        if (!AccountStatus.ACTIVE.name().equals(account.getStatus())) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        }
    }

    private AccountEntity lockAccountById(Long accountId) {
        return accountMapper.selectOne(
                new LambdaQueryWrapper<AccountEntity>()
                        .eq(AccountEntity::getId, accountId)
                        .last("FOR UPDATE")
        );
    }

    private LoginVO issueAndRecordSession(AccountEntity account, String clientType) {
        return issueAndRecordSession(account, clientType, null, null);
    }

    private LoginVO issueAndRecordSession(
            AccountEntity account,
            String clientType,
            String verifiedPasswordHash,
            String rawPassword
    ) {
        // 与 AdminAccountService.updateAccountStatus、changePassword 共享同一 account(id) 行锁，
        // 保证并发“登录签发会话”“改密”“停用吊销会话”严格串行，杜绝复启后残留未吊销会话或沿用旧密码签发会话
        AccountEntity locked = lockAccountById(account.getId());
        if (locked == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        assertAccountActive(locked);
        if (verifiedPasswordHash != null) {
            String latestHash = locked.getPasswordHash();
            if (latestHash == null) {
                throw new BizException(ErrorCode.INVALID_CREDENTIALS);
            }
            if (!latestHash.equals(verifiedPasswordHash)
                    && (rawPassword == null || !passwordEncoder.matches(rawPassword, latestHash))) {
                throw new BizException(ErrorCode.INVALID_CREDENTIALS);
            }
        }

        AccountRole role = AccountRole.valueOf(locked.getRole());
        JwtService.IssuedToken issued = jwtService.issueToken(locked.getId(), role);

        UserSessionEntity session = new UserSessionEntity();
        session.setAccountId(locked.getId());
        session.setJti(issued.jti());
        session.setClientType(clientType);
        session.setIssuedAt(issued.issuedAt());
        session.setExpiredAt(issued.expiredAt());
        userSessionMapper.insert(session);

        return new LoginVO(
                issued.token(),
                issued.expiredAt().format(JwtService.TIME_FORMATTER),
                AccountVO.from(locked)
        );
    }

    private String resolveNickname(String requested, String openid) {
        if (requested != null && !requested.isBlank()) {
            return requested.trim();
        }
        String suffix = openid.length() > 4 ? openid.substring(openid.length() - 4) : openid;
        return "食见同学_" + suffix;
    }

    private record DevAccountSeed(
            AccountType accountType,
            AccountRole role,
            String nickname,
            Long boundCanteenId,
            Long boundStallId
    ) {
    }
}
