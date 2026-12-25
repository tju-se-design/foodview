package com.foodview.account.controller;

import com.foodview.account.dto.CreateInternalAccountDTO;
import com.foodview.account.dto.UpdateAccountStatusDTO;
import com.foodview.account.security.CurrentUser;
import com.foodview.account.service.AdminAccountService;
import com.foodview.account.vo.AccountVO;
import com.foodview.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/accounts")
@PreAuthorize("hasRole('OPERATOR')")
public class AdminAccountController {

    private final AdminAccountService adminAccountService;

    public AdminAccountController(AdminAccountService adminAccountService) {
        this.adminAccountService = adminAccountService;
    }

    @PostMapping
    public ApiResponse<AccountVO> create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateInternalAccountDTO dto
    ) {
        return ApiResponse.ok(adminAccountService.createInternalAccount(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), dto));
    }

    @PatchMapping("/{id}/status")
    public ApiResponse<AccountVO> updateStatus(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long id,
            @Valid @RequestBody UpdateAccountStatusDTO dto
    ) {
        return ApiResponse.ok(adminAccountService.updateAccountStatus(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), id, dto));
    }
}
