package com.foodview.account.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.foodview.account.dto.CreateInternalAccountDTO;
import com.foodview.account.dto.UpdateAccountStatusDTO;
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
import com.foodview.account.vo.CreatedAccountVO;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import com.foodview.shop.service.ShopScopeService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;

@Service
public class AdminAccountService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private final ShopScopeService shopScopeService;
    private final AccountMapper accountMapper;
    private final UserSessionMapper userSessionMapper;
    private final PasswordEncoder passwordEncoder;
    private final DataScopeChecker dataScopeChecker;

    public AdminAccountService(
            AccountMapper accountMapper,
            UserSessionMapper userSessionMapper,
            PasswordEncoder passwordEncoder,
            DataScopeChecker dataScopeChecker,
            ShopScopeService shopScopeService
    ) {
        this.shopScopeService = shopScopeService;
        this.accountMapper = accountMapper;
        this.userSessionMapper = userSessionMapper;
        this.passwordEncoder = passwordEncoder;
        this.dataScopeChecker = dataScopeChecker;
    }

    @Transactional(rollbackFor = Exception.class)
    public CreatedAccountVO createInternalAccount(Long operatorId, String jti, CreateInternalAccountDTO dto) {
        dataScopeChecker.assertOperator(operatorId, jti);
        validateRoleAndScope(dto.role(), dto.boundCanteenId(), dto.boundStallId());

        if (dto.boundCanteenId() != null) {
            shopScopeService.requireBinding(dto.boundCanteenId(), dto.boundStallId());
        }
        String normalizedUsername = dto.username().trim();
        Long existing = accountMapper.selectCount(
                new LambdaQueryWrapper<AccountEntity>().eq(AccountEntity::getUsername, normalizedUsername)
        );
        if (existing != null && existing > 0) {
            throw new BizException(ErrorCode.USERNAME_ALREADY_EXISTS);
        }

        AccountEntity entity = new AccountEntity();
        entity.setAccountType(AccountType.INTERNAL.name());
        entity.setRole(dto.role().name());
        entity.setUsername(normalizedUsername);
        byte[] random = new byte[16];
        RANDOM.nextBytes(random);
        String initialPassword = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        entity.setPasswordHash(passwordEncoder.encode(initialPassword));
        entity.setMustChangePassword(true);
        entity.setNickname(dto.nickname().trim());
        entity.setBoundCanteenId(dto.boundCanteenId());
        entity.setBoundStallId(dto.boundStallId());
        entity.setStatus(AccountStatus.ACTIVE.name());

        try {
            accountMapper.insert(entity);
        } catch (DuplicateKeyException ex) {
            throw new BizException(ErrorCode.USERNAME_ALREADY_EXISTS);
        }
        return new CreatedAccountVO(AccountVO.from(entity), initialPassword);
    }

    @Transactional(rollbackFor = Exception.class)
    public AccountVO updateAccountStatus(Long operatorId, String jti, Long targetAccountId, UpdateAccountStatusDTO dto) {
        dataScopeChecker.assertOperator(operatorId, jti);
        // 与 AuthService.issueAndRecordSession / changePassword 共享 account(id) 行锁，
        // 确保停用与会话签发、改密严格串行
        AccountEntity target = accountMapper.selectOne(
                new LambdaQueryWrapper<AccountEntity>()
                        .eq(AccountEntity::getId, targetAccountId)
                        .last("FOR UPDATE")
        );
        if (target == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "账号不存在");
        }
        if (!AccountType.INTERNAL.name().equals(target.getAccountType())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅允许通过此接口启停内部账号");
        }
        if (operatorId.equals(targetAccountId) && dto.status() == AccountStatus.DISABLED) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不能停用当前登录的运营账号");
        }

        // 定向仅更新 status 列，避免并发改密时用旧实体覆盖 password_hash 或 must_change_password
        accountMapper.update(
                null,
                new UpdateWrapper<AccountEntity>()
                        .eq("id", targetAccountId)
                        .eq("account_type", AccountType.INTERNAL.name())
                        .set("status", dto.status().name())
        );
        target.setStatus(dto.status().name());

        if (dto.status() == AccountStatus.DISABLED) {
            userSessionMapper.update(
                    null,
                    new UpdateWrapper<UserSessionEntity>()
                            .eq("account_id", targetAccountId)
                            .isNull("revoked_at")
                            .set("revoked_at", LocalDateTime.now(JwtService.APP_ZONE))
            );
        }
        return AccountVO.from(target);
    }

    private void validateRoleAndScope(AccountRole role, Long boundCanteenId, Long boundStallId) {
        switch (role) {
            case STUDENT -> throw new BizException(ErrorCode.INVALID_PARAM, "学生账号通过微信授权创建，不可在此分配");
            case STALL_STAFF -> {
                if (boundStallId == null || boundCanteenId == null) {
                    throw new BizException(ErrorCode.INVALID_PARAM, "档口员工必须同时绑定所属食堂与档口");
                }
            }
            case CANTEEN_ADMIN -> {
                if (boundCanteenId == null || boundStallId != null) {
                    throw new BizException(ErrorCode.INVALID_PARAM, "食堂管理员必须绑定所属食堂且不可绑定具体档口");
                }
            }
            case SCHOOL_ADMIN, OPERATOR -> {
                if (boundCanteenId != null || boundStallId != null) {
                    throw new BizException(ErrorCode.INVALID_PARAM, "校方管理员与平台运营不可绑定具体食堂或档口");
                }
            }
        }
    }
}
