package com.foodview.account.security;

import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * 从已验签 JWT 提取当前账号 ID 与会话 jti。
 */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static Long accountId(Jwt jwt) {
        if (jwt == null || jwt.getSubject() == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException ex) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
    }

    public static String jti(Jwt jwt) {
        if (jwt == null || jwt.getId() == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return jwt.getId();
    }
}
