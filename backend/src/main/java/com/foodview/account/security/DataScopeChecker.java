package com.foodview.account.security;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.foodview.account.entity.AccountEntity;
import com.foodview.account.entity.UserSessionEntity;
import com.foodview.account.enums.AccountRole;
import com.foodview.account.enums.AccountStatus;
import com.foodview.account.mapper.AccountMapper;
import com.foodview.account.mapper.UserSessionMapper;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * 全站唯一数据范围与账号实时状态校验契约（P1 提供，P2/P3/P4/P5 统一调用）。
 * 每次受保护操作实时查库，确保停用或调岗立即生效，不依赖 7 天 JWT 过期。
 */
@Component
public class DataScopeChecker {

    private final AccountMapper accountMapper;
    private final UserSessionMapper userSessionMapper;

    public DataScopeChecker(AccountMapper accountMapper, UserSessionMapper userSessionMapper) {
        this.accountMapper = accountMapper;
        this.userSessionMapper = userSessionMapper;
    }

    public AccountEntity requireActiveAccount(Long accountId) {
        AccountEntity account = accountMapper.selectById(accountId);
        if (account == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        if (!AccountStatus.ACTIVE.name().equals(account.getStatus())) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        }
        return account;
    }

    public AccountEntity requireActiveSession(Long accountId, String jti) {
        AccountEntity account = requireActiveAccount(accountId);
        UserSessionEntity session = userSessionMapper.selectOne(
                new LambdaQueryWrapper<UserSessionEntity>()
                        .eq(UserSessionEntity::getAccountId, accountId)
                        .eq(UserSessionEntity::getJti, jti)
                        .last("LIMIT 1")
        );
        if (session == null || session.getRevokedAt() != null) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "登录会话已失效，请重新登录");
        }
        return account;
    }

    /**
     * 校验档口级写操作权限：本档口 STALL_STAFF 或所属食堂 CANTEEN_ADMIN 可通过。
     */
    public AccountEntity assertStallAccess(Long accountId, Long targetStallId, Long targetCanteenId) {
        AccountEntity account = requireActiveAccount(accountId);
        if (AccountRole.STALL_STAFF.name().equals(account.getRole())) {
            boolean stallMatches = targetStallId != null && Objects.equals(account.getBoundStallId(), targetStallId);
            boolean canteenMatches = targetCanteenId == null || Objects.equals(account.getBoundCanteenId(), targetCanteenId);
            if (stallMatches && canteenMatches) {
                return account;
            }
            throw new BizException(ErrorCode.DATA_SCOPE_FORBIDDEN);
        }
        if (AccountRole.CANTEEN_ADMIN.name().equals(account.getRole())) {
            if (targetCanteenId != null && Objects.equals(account.getBoundCanteenId(), targetCanteenId)) {
                return account;
            }
            throw new BizException(ErrorCode.DATA_SCOPE_FORBIDDEN);
        }
        throw new BizException(ErrorCode.DATA_SCOPE_FORBIDDEN);
    }

    /**
     * 校验食堂级写操作权限：仅所属食堂 CANTEEN_ADMIN 可通过。
     */
    public AccountEntity assertCanteenAccess(Long accountId, Long targetCanteenId) {
        AccountEntity account = requireActiveAccount(accountId);
        if (AccountRole.CANTEEN_ADMIN.name().equals(account.getRole())
                && targetCanteenId != null
                && Objects.equals(account.getBoundCanteenId(), targetCanteenId)) {
            return account;
        }
        throw new BizException(ErrorCode.DATA_SCOPE_FORBIDDEN);
    }

    /**
     * 校验食堂/全校只读数据访问权限：SCHOOL_ADMIN 可看全校，CANTEEN_ADMIN 仅限本食堂。
     */
    public AccountEntity assertCanteenReadAccess(Long accountId, Long targetCanteenId) {
        AccountEntity account = requireActiveAccount(accountId);
        if (AccountRole.SCHOOL_ADMIN.name().equals(account.getRole())) {
            return account;
        }
        if (AccountRole.CANTEEN_ADMIN.name().equals(account.getRole())
                && targetCanteenId != null
                && Objects.equals(account.getBoundCanteenId(), targetCanteenId)) {
            return account;
        }
        throw new BizException(ErrorCode.DATA_SCOPE_FORBIDDEN);
    }

    public AccountEntity assertSchoolAdmin(Long accountId) {
        AccountEntity account = requireActiveAccount(accountId);
        if (!AccountRole.SCHOOL_ADMIN.name().equals(account.getRole())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return account;
    }

    public AccountEntity assertOperator(Long accountId) {
        AccountEntity account = requireActiveAccount(accountId);
        if (!AccountRole.OPERATOR.name().equals(account.getRole())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return account;
    }
}
