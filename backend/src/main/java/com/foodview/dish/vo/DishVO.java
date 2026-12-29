package com.foodview.dish.vo;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

public record DishVO(
        Long stallDishId, Long dishArchiveId, Long stallId, Long canteenId,
        String dishName, String category, String description, String canteenName, String stallName,
        String floorLocation, Integer priceCents, String supplyStatus, String listingStatus,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime limitedStartAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime limitedEndAt
) {

    public record Archive(Long id, String dishName, String category) {
    }
}
