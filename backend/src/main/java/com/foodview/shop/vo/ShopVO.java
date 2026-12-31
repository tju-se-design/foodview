package com.foodview.shop.vo;

import com.foodview.shop.entity.StallEntity;

import java.util.List;

public final class ShopVO {

    private ShopVO() {
    }

    public record Canteen(
            Long id, String name, String location, String openHours, String description,
            Integer minPriceCents, Integer maxPriceCents, String status, Long listedDishCount
    ) {
    }

    public record Stall(Long id, Long canteenId, String name, String floorLocation, String openHours, String status) {

        public static Stall from(StallEntity stall) {
            return new Stall(stall.getId(), stall.getCanteenId(), stall.getName(),
                    stall.getFloorLocation(), stall.getOpenHours(), stall.getStatus());
        }
    }

    public record CategoryCount(String category, Long count) {
    }

    public record PriceBand(Long minPriceCents, Long maxPriceCents, Long count) {
    }

    public record CanteenDetail(Canteen canteen, List<Stall> stalls,
                                List<CategoryCount> categories, List<PriceBand> priceBands) {
    }
}
