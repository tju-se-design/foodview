package com.foodview.cocreation.controller;

import com.foodview.account.security.CurrentUser;
import com.foodview.cocreation.dto.ProposalAuditDTO;
import com.foodview.cocreation.service.ProposalReviewService;
import com.foodview.common.api.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ProposalReviewController {
    private final ProposalReviewService reviews;

    public ProposalReviewController(ProposalReviewService reviews) {
        this.reviews = reviews;
    }

    @PostMapping("/ops/proposals/{id}/audit")
    @PreAuthorize("hasRole('OPERATOR')")
    public ApiResponse<Void> audit(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable @Positive Long id,
            @Valid @RequestBody ProposalAuditDTO dto
    ) {
        reviews.audit(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), id, dto.decision(), dto.rejectReason());
        return ApiResponse.ok();
    }
}
