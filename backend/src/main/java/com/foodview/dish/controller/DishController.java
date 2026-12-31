package com.foodview.dish.controller;

import com.foodview.account.security.CurrentUser;
import com.foodview.common.api.ApiResponse;
import com.foodview.common.api.PageResult;
import com.foodview.dish.dto.DishDTO;
import com.foodview.dish.service.DishService;
import com.foodview.dish.vo.DishVO;
import com.foodview.feedback.service.ReviewSummaryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class DishController {

    private final DishService dishes;
    private final ReviewSummaryService summaries;

    public DishController(DishService dishes, ReviewSummaryService summaries) {
        this.dishes = dishes;
        this.summaries = summaries;
    }

    @GetMapping("/dishes/search")
    public ApiResponse<PageResult<DishVO.Rated>> search(
            @RequestParam @NotBlank @Size(max = 64) String keyword,
            @RequestParam(required = false) @Positive Long canteenId,
            @RequestParam(required = false) @Size(max = 32) String category,
            @RequestParam(required = false) @PositiveOrZero Integer minPriceCents,
            @RequestParam(required = false) @PositiveOrZero Integer maxPriceCents,
            @RequestParam(defaultValue = "RELEVANCE") DishDTO.SearchSort sort,
            @RequestParam(defaultValue = "1") @Positive int page,
            @RequestParam(defaultValue = "20") @Positive @Max(100) int size
    ) {
        var filter = new DishDTO.SearchFilter(keyword, canteenId, category, minPriceCents, maxPriceCents, sort);
        var result = dishes.search(filter, page, size);
        var scores = summaries.summarizeArchives(result.records().stream().map(DishVO::dishArchiveId).distinct().toList());
        var records = result.records().stream()
                .map(dish -> new DishVO.Rated(dish, scores.get(dish.dishArchiveId()))).toList();
        return ApiResponse.ok(new PageResult<>(records, result.total(), result.page(), result.size()));
    }

    @GetMapping("/stall-dishes/{id}")
    public ApiResponse<DishVO.Rated> detail(@PathVariable Long id) {
        var dish = dishes.requireListed(id);
        return ApiResponse.ok(new DishVO.Rated(dish, summaries.summarizeArchive(dish.dishArchiveId())));
    }

    @GetMapping("/staff/stalls/{id}/dishes")
    @PreAuthorize("hasAnyRole('STALL_STAFF', 'CANTEEN_ADMIN')")
    public ApiResponse<List<DishVO>> managedDishes(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return ApiResponse.ok(dishes.listManagedStallDishes(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), id));
    }

    @GetMapping("/admin/dish-archives")
    @PreAuthorize("hasRole('CANTEEN_ADMIN')")
    public ApiResponse<PageResult<DishVO.Archive>> findArchives(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam @NotBlank @Size(max = 64) String keyword,
            @RequestParam(defaultValue = "1") @Positive int page,
            @RequestParam(defaultValue = "20") @Positive @Max(100) int size
    ) {
        return ApiResponse.ok(dishes.findArchives(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), keyword, page, size));
    }

    @PostMapping("/admin/stalls/{stallId}/dishes")
    @PreAuthorize("hasRole('CANTEEN_ADMIN')")
    public ApiResponse<Long> create(@AuthenticationPrincipal Jwt jwt, @PathVariable Long stallId,
                                    @Valid @RequestBody DishDTO.Create dto) {
        return ApiResponse.ok(dishes.create(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), stallId, dto));
    }

    @RequestMapping(value = "/admin/stall-dishes/{id}/listing", method = {RequestMethod.POST, RequestMethod.PATCH})
    @PreAuthorize("hasRole('CANTEEN_ADMIN')")
    public ApiResponse<Void> updateListing(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                           @Valid @RequestBody DishDTO.Listing dto) {
        dishes.updateListing(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), id, dto);
        return ApiResponse.ok();
    }

    @RequestMapping(value = "/staff/stall-dishes/{id}/supply", method = {RequestMethod.POST, RequestMethod.PATCH})
    @PreAuthorize("hasAnyRole('STALL_STAFF', 'CANTEEN_ADMIN')")
    public ApiResponse<Void> updateSupply(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                          @Valid @RequestBody DishDTO.Supply dto) {
        dishes.updateSupply(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), id, dto);
        return ApiResponse.ok();
    }

    @RequestMapping(value = "/staff/stall-dishes/{id}/price", method = {RequestMethod.POST, RequestMethod.PATCH})
    @PreAuthorize("hasAnyRole('STALL_STAFF', 'CANTEEN_ADMIN')")
    public ApiResponse<Void> updatePrice(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
                                         @Valid @RequestBody DishDTO.Price dto) {
        dishes.updatePrice(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), id, dto);
        return ApiResponse.ok();
    }
}
