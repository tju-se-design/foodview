package com.foodview.cocreation.controller;

import com.foodview.account.security.CurrentUser;
import com.foodview.cocreation.dto.ProposalCreateDTO;
import com.foodview.cocreation.service.ProposalService;
import com.foodview.cocreation.vo.ProposalVO;
import com.foodview.common.api.ApiResponse;
import com.foodview.common.api.PageResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/proposals")
public class ProposalController {
    private final ProposalService service;

    public ProposalController(ProposalService service) {
        this.service = service;
    }

    @GetMapping("/matches")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<List<ProposalVO.Match>> matches(@AuthenticationPrincipal Jwt jwt,
                                                       @RequestParam @NotBlank String proposedName) {
        return ApiResponse.ok(service.matches(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), proposedName));
    }

    @PostMapping
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Long> submit(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ProposalCreateDTO dto) {
        return ApiResponse.ok(service.submit(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), dto));
    }

    @GetMapping
    public ApiResponse<PageResult<ProposalVO>> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "1") @Positive @Max(2147483647) long page,
            @RequestParam(defaultValue = "20") @Positive @Max(100) long size,
            @RequestParam(defaultValue = "LATEST") ProposalService.Sort sortBy) {
        return ApiResponse.ok(service.list(jwt == null ? null : CurrentUser.accountId(jwt),
                jwt == null ? null : CurrentUser.jti(jwt), page, size, sortBy));
    }

    @PutMapping("/{id}/vote")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Void> vote(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long id) {
        service.vote(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), id);
        return ApiResponse.ok();
    }

    @DeleteMapping("/{id}/vote")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Void> withdraw(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive long id) {
        service.withdraw(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), id);
        return ApiResponse.ok();
    }
}
