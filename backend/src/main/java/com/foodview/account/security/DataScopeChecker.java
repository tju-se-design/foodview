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
 * 全站唯一数据范围、会话有效性与账号实时状态校验契约（P1 提供，P2/P3/P4/P5 统一调用）。
 * 每次受保护操作实时查库，确保停用、调岗与首登强制改密立即生效，不依赖 7 天 JWT 过期。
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
        return requireActiveAccount(accountId, false);
    }

    public AccountEntity requireActiveAccount(Long accountId, boolean allowMustChangePassword) {
        AccountEntity account = accountMapper.selectById(accountId);
        if (account == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        if (!AccountStatus.ACTIVE.name().equals(account.getStatus())) {
            throw new BizException(ErrorCode.ACCOUNT_DISABLED);
        }
        if (!allowMustChangePassword && Boolean.TRUE.equals(account.getMustChangePassword())) {
            throw new BizException(ErrorCode.MUST_CHANGE_PASSWORD);
        }
        return account;
    }

    public AccountEntity requireActiveSession(Long accountId, String jti) {
        return requireActiveSession(accountId, jti, false);
    }

    /**
     * 仅限 GET /auth/me 与 POST /auth/change-password 使用：校验会话未吊销且账号启用，但放行首次登录待改密状态。
     */
    public AccountEntity requireActiveSessionAllowPasswordChange(Long accountId, String jti) {
        return requireActiveSession(accountId, jti, true);
    }

    private AccountEntity requireActiveSession(Long accountId, String jti, boolean allowMustChangePassword) {
        // 先校验账号存在与启用状态，再校验会话未吊销（401），最后校验首登强制改密（403/1004），
        // 避免已吊销会话被 403/1004 掩盖
        AccountEntity account = requireActiveAccount(accountId, true);
        UserSessionEntity session = userSessionMapper.selectOne(
                new LambdaQueryWrapper<UserSessionEntity>()
                        .eq(UserSessionEntity::getAccountId, accountId)
                        .eq(UserSessionEntity::getJti, jti)
                        .last("LIMIT 1")
        );
        if (session == null || session.getRevokedAt() != null) {
            throw new BizException(ErrorCode.UNAUTHORIZED, "登录会话已失效，请重新登录");
        }
        if (!allowMustChangePassword && Boolean.TRUE.equals(account.getMustChangePassword())) {
            throw new BizException(ErrorCode.MUST_CHANGE_PASSWORD);
        }
        return account;
    }

    /**
     * 组合校验（推荐各业务域优先调用）：同时核验会话未吊销、账号启用、已完成首登改密与档口写权限。
     */
    public AccountEntity assertStallAccess(Long accountId, String jti, Long targetStallId, Long targetCanteenId) {
        AccountEntity account = requireActiveSession(accountId, jti);
        return checkStallScope(account, targetStallId, targetCanteenId);
    }

    public AccountEntity assertStallAccess(Long accountId, Long targetStallId, Long targetCanteenId) {
        AccountEntity account = requireActiveAccount(accountId);
        return checkStallScope(account, targetStallId, targetCanteenId);
    }

    /**
     * 组合校验（推荐各业务域优先调用）：同时核验会话未吊销与食堂写权限。
     */
    public AccountEntity assertCanteenAccess(Long accountId, String jti, Long targetCanteenId) {
        AccountEntity account = requireActiveSession(accountId, jti);
        return checkCanteenScope(account, targetCanteenId);
    }

    public AccountEntity assertCanteenAccess(Long accountId, Long targetCanteenId) {
        AccountEntity account = requireActiveAccount(accountId);
        return checkCanteenScope(account, targetCanteenId);
    }

    /**
     * 组合校验（推荐各业务域优先调用）：同时核验会话未吊销与食堂/全校只读权限。
     */
    public AccountEntity assertCanteenReadAccess(Long accountId, String jti, Long targetCanteenId) {
        AccountEntity account = requireActiveSession(accountId, jti);
        return checkCanteenReadScope(account, targetCanteenId);
    }

    public AccountEntity assertCanteenReadAccess(Long accountId, Long targetCanteenId) {
        AccountEntity account = requireActiveAccount(accountId);
        return checkCanteenReadScope(account, targetCanteenId);
    }

    public AccountEntity assertSchoolAdmin(Long accountId, String jti) {
        AccountEntity account = requireActiveSession(accountId, jti);
        if (!AccountRole.SCHOOL_ADMIN.name().equals(account.getRole())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return account;
    }

    public AccountEntity assertSchoolAdmin(Long accountId) {
        AccountEntity account = requireActiveAccount(accountId);
        if (!AccountRole.SCHOOL_ADMIN.name().equals(account.getRole())) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        return account;
    }

    public AccountEntity assertOperator(Long accountId, String jti) {
        AccountEntity account = requireActiveSession(accountId, jti);
        if (!AccountRole.OPERATOR.name().equals(account.getRole())) {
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

    private AccountEntity checkStallScope(AccountEntity account, Long targetStallId, Long targetCanteenId) {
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

    private AccountEntity checkCanteenScope(AccountEntity account, Long targetCanteenId) {
        if (AccountRole.CANTEEN_ADMIN.name().equals(account.getRole())
                && targetCanteenId != null
                && Objects.equals(account.getBoundCanteenId(), targetCanteenId)) {
            return account;
        }
        throw new BizException(ErrorCode.DATA_SCOPE_FORBIDDEN);
    }

    private AccountEntity checkCanteenReadScope(AccountEntity account, Long targetCanteenId) {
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
}
