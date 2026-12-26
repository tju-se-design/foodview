package com.foodview.account.controller;

import com.foodview.account.dto.DevLoginDTO;
import com.foodview.account.service.AuthService;
import com.foodview.account.vo.LoginVO;
import com.foodview.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 仅在本地 dev profile 且配置显式开启时注册的开发/演示测试登录端点（UC-601 备选流 2c）。
 * 生产环境不会注册此 Controller，请求 /api/auth/dev-login 将直接返回 404。
 */
@RestController
@Profile("dev")
@ConditionalOnProperty(name = "foodview.dev-login.enabled", havingValue = "true")
@RequestMapping("/auth")
public class DevAuthController {

    private final AuthService authService;

    public DevAuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/dev-login")
    public ApiResponse<LoginVO> devLogin(@Valid @RequestBody DevLoginDTO dto) {
        return ApiResponse.ok(authService.devLogin(dto));
    }
}
