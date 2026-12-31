package com.foodview.shop.controller;

import com.foodview.account.security.CurrentUser;
import com.foodview.common.api.ApiResponse;
import com.foodview.shop.dto.StallDTO;
import com.foodview.shop.service.ShopService;
import com.foodview.shop.vo.ShopVO;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class ShopController {

    private final ShopService shops;

    public ShopController(ShopService shops) {
        this.shops = shops;
    }

    @GetMapping("/canteens")
    public ApiResponse<List<ShopVO.Canteen>> listCanteens() {
        return ApiResponse.ok(shops.listCanteens());
    }

    @GetMapping("/canteens/{id}")
    public ApiResponse<ShopVO.CanteenDetail> getCanteen(@PathVariable Long id) {
        return ApiResponse.ok(shops.getCanteen(id));
    }

    @GetMapping("/admin/stalls")
    @PreAuthorize("hasRole('CANTEEN_ADMIN')")
    public ApiResponse<List<ShopVO.Stall>> listManagedStalls(
            @AuthenticationPrincipal Jwt jwt, @RequestParam Long canteenId
    ) {
        return ApiResponse.ok(shops.listManagedStalls(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), canteenId));
    }

    @PostMapping("/admin/stalls")
    @PreAuthorize("hasRole('CANTEEN_ADMIN')")
    public ApiResponse<ShopVO.Stall> createStall(
            @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody StallDTO.Create dto
    ) {
        return ApiResponse.ok(shops.createStall(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), dto));
    }

    @PutMapping("/admin/stalls/{id}")
    @PreAuthorize("hasRole('CANTEEN_ADMIN')")
    public ApiResponse<ShopVO.Stall> updateStall(
            @AuthenticationPrincipal Jwt jwt, @PathVariable Long id, @Valid @RequestBody StallDTO.Update dto
    ) {
        return ApiResponse.ok(shops.updateStall(CurrentUser.accountId(jwt), CurrentUser.jti(jwt), id, dto));
    }
}
