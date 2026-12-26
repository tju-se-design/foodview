package com.foodview.dish.controller;

import com.foodview.account.security.CurrentUser;
import com.foodview.common.api.ApiResponse;
import com.foodview.common.api.PageResult;
import com.foodview.dish.dto.DishDTO;
import com.foodview.dish.service.DishService;
import com.foodview.dish.vo.DishVO;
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

    public DishController(DishService dishes) {
        this.dishes = dishes;
    }

    @GetMapping("/dishes/search")
    public ApiResponse<PageResult<DishVO>> search(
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
        return ApiResponse.ok(dishes.search(filter, page, size));
    }

    @GetMapping("/stall-dishes/{id}")
    public ApiResponse<DishVO> detail(@PathVariable Long id) {
        return ApiResponse.ok(dishes.requireListed(id));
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
