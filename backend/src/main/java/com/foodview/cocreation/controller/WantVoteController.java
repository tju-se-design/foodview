package com.foodview.cocreation.controller;

import com.foodview.account.security.CurrentUser;
import com.foodview.cocreation.service.WantVoteService;
import com.foodview.cocreation.vo.WantVoteVO;
import com.foodview.common.api.ApiResponse;
import jakarta.validation.constraints.Positive;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/dishes/{archiveId}/want-vote")
public class WantVoteController {
    private final WantVoteService votes;

    public WantVoteController(WantVoteService votes) {
        this.votes = votes;
    }

    @GetMapping
    public ApiResponse<WantVoteVO> summary(@PathVariable @Positive Long archiveId, @AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(votes.summary(archiveId, jwt == null ? null : CurrentUser.accountId(jwt),
                jwt == null ? null : CurrentUser.jti(jwt)));
    }

    @PutMapping
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<WantVoteVO> vote(@PathVariable @Positive Long archiveId, @AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(votes.vote(archiveId, CurrentUser.accountId(jwt), CurrentUser.jti(jwt)));
    }

    @DeleteMapping
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<WantVoteVO> withdraw(@PathVariable @Positive Long archiveId, @AuthenticationPrincipal Jwt jwt) {
        return ApiResponse.ok(votes.withdraw(archiveId, CurrentUser.accountId(jwt), CurrentUser.jti(jwt)));
    }
}
