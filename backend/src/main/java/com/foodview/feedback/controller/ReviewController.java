package com.foodview.feedback.controller;

import com.foodview.account.security.CurrentUser;
import com.foodview.common.api.ApiResponse;
import com.foodview.common.api.PageResult;
import com.foodview.feedback.dto.ReviewDTO;
import com.foodview.feedback.dto.ReviewDTO.TicketStatus;
import com.foodview.feedback.service.ReviewService;
import com.foodview.feedback.vo.ReviewVO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ReviewController {

    private final ReviewService reviews;

    public ReviewController(ReviewService reviews) {
        this.reviews = reviews;
    }

    @PostMapping("/reviews")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<ReviewVO.Created> create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody ReviewDTO dto) {
        return ApiResponse.ok(reviews.createReview(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), dto));
    }

    @GetMapping("/stall-dishes/{stallDishId}/reviews")
    public ApiResponse<PageResult<ReviewVO.PublicReview>> listPublic(
            @PathVariable @Positive Long stallDishId,
            @RequestParam(defaultValue = "1") @Positive int page,
            @RequestParam(defaultValue = "20") @Positive @Max(100) int size
    ) {
        return ApiResponse.ok(reviews.listPublic(stallDishId, page, size));
    }

    @GetMapping("/my/feedback-tickets")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<PageResult<ReviewVO.MyTicket>> listMine(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) TicketStatus status,
            @RequestParam(defaultValue = "1") @Positive int page,
            @RequestParam(defaultValue = "20") @Positive @Max(100) int size
    ) {
        return ApiResponse.ok(reviews.listMine(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), status, page, size));
    }
}
