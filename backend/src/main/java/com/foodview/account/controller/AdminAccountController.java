package com.foodview.account.controller;

import com.foodview.account.dto.CreateInternalAccountDTO;
import com.foodview.account.dto.UpdateAccountStatusDTO;
import com.foodview.account.security.CurrentUser;
import com.foodview.account.service.AdminAccountService;
import com.foodview.account.vo.AccountVO;
import com.foodview.account.vo.CreatedAccountVO;
import com.foodview.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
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
    public ApiResponse<CreatedAccountVO> create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateInternalAccountDTO dto
    ) {
        return ApiResponse.ok(adminAccountService.createInternalAccount(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), dto));
    }

    /**
     * 微信小程序 wx.request 不支持 HTTP PATCH，同时支持 POST（双端主调）与 PATCH（兼容保留）。
     */
    @RequestMapping(value = "/{id}/status", method = {RequestMethod.POST, RequestMethod.PATCH})
    public ApiResponse<AccountVO> updateStatus(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable Long id,
            @Valid @RequestBody UpdateAccountStatusDTO dto
    ) {
        return ApiResponse.ok(adminAccountService.updateAccountStatus(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), id, dto));
    }
}
