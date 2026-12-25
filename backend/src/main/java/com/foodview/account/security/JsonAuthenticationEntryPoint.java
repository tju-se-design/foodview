package com.foodview.account.security;

import com.foodview.common.api.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 过滤器链认证失败处理器：确保未登录/Token 无效时也输出统一 JSON 信封。
 */
public class JsonAuthenticationEntryPoint implements AuthenticationEntryPoint {

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException
    ) throws IOException {
        writeError(response, ErrorCode.UNAUTHORIZED);
    }

    static void writeError(HttpServletResponse response, ErrorCode errorCode) throws IOException {
        response.setStatus(errorCode.httpStatus().value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        String escapedMsg = errorCode.message().replace("\\", "\\\\").replace("\"", "\\\"");
        String body = "{\"code\":" + errorCode.code() + ",\"message\":\"" + escapedMsg + "\",\"data\":null}";
        response.getWriter().write(body);
    }
}
