package com.foodview.account.security;

import com.foodview.common.api.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;

/**
 * 过滤器链鉴权拒绝处理器：确保角色不足时输出 HTTP 403 与统一 JSON 信封。
 */
public class JsonAccessDeniedHandler implements AccessDeniedHandler {

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException
    ) throws IOException {
        JsonAuthenticationEntryPoint.writeError(response, ErrorCode.FORBIDDEN);
    }
}
