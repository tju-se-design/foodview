package com.foodview.account.controller;

import com.foodview.account.dto.ChangePasswordDTO;
import com.foodview.account.dto.InternalLoginDTO;
import com.foodview.account.dto.WeChatLoginDTO;
import com.foodview.account.security.CurrentUser;
import com.foodview.account.service.AuthService;
import com.foodview.account.vo.AccountVO;
import com.foodview.account.vo.LoginVO;
import com.foodview.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/wechat-login")
    public ApiResponse<LoginVO> wechatLogin(@Valid @RequestBody WeChatLoginDTO dto) {
        return ApiResponse.ok(authService.wechatLogin(dto));
    }

    @PostMapping("/internal-login")
    public ApiResponse<LoginVO> internalLogin(@Valid @RequestBody InternalLoginDTO dto) {
        return ApiResponse.ok(authService.internalLogin(dto));
    }

    @PostMapping("/change-password")
    @PreAuthorize("hasAnyRole('STALL_STAFF','CANTEEN_ADMIN','SCHOOL_ADMIN','OPERATOR')")
    public ApiResponse<Void> changePassword(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody ChangePasswordDTO dto
    ) {
        authService.changePassword(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), dto);
        return ApiResponse.ok();
    }

    @GetMapping("/me")
    public ApiResponse<AccountVO> me(@AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(authService.getCurrentAccount(CurrentUser.accountId(jwt), CurrentUser.jti(jwt)));
    }
}
