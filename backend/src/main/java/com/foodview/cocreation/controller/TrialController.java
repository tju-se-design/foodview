package com.foodview.cocreation.controller;

import com.foodview.account.security.CurrentUser;
import com.foodview.cocreation.dto.TrialDTO;
import com.foodview.cocreation.service.TrialService;
import com.foodview.cocreation.vo.TrialVO;
import com.foodview.common.api.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/trials")
@RequiredArgsConstructor
public class TrialController {
    private final TrialService trials;

    @PostMapping
    @PreAuthorize("hasRole('CANTEEN_ADMIN')")
    public ApiResponse<TrialVO> create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody TrialDTO.Create form) {
        return ApiResponse.ok(trials.create(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), form));
    }

    @GetMapping("/current")
    @PreAuthorize("hasAnyRole('STUDENT','CANTEEN_ADMIN')")
    public ApiResponse<TrialVO> current(@AuthenticationPrincipal Jwt jwt, @RequestParam @Positive Long stallDishId) {
        return ApiResponse.ok(trials.current(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), stallDishId));
    }

    @PostMapping("/{id}/end")
    @PreAuthorize("hasRole('CANTEEN_ADMIN')")
    public ApiResponse<Void> end(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive Long id) {
        trials.end(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), id);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/feedbacks")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Void> feedback(@AuthenticationPrincipal Jwt jwt, @PathVariable @Positive Long id,
                                      @Valid @RequestBody TrialDTO.Feedback form) {
        trials.submit(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), id, form);
        return ApiResponse.ok();
    }
}
