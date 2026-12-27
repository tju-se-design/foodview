package com.foodview.dish.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.OptBoolean;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public final class DishDTO {

    private DishDTO() {
    }

    public enum ListingStatus {
        LISTED, OFF_SHELF
    }

    public enum SupplyStatus {
        AVAILABLE, SOLD_OUT, REGULAR_LIMITED
    }

    public enum SearchSort {
        RELEVANCE, PRICE_ASC
    }

    public record SearchFilter(
            String keyword, Long canteenId, String category, Integer minPriceCents, Integer maxPriceCents, SearchSort sort
    ) {
        public SearchFilter {
            keyword = keyword.strip();
            category = category == null || category.isBlank() ? null : category.strip();
        }
    }

    public record Create(
            @Positive Long dishArchiveId,
            @Size(max = 64) String dishName,
            @Size(max = 32) String category,
            @Size(max = 500) String description,
            @NotNull @Positive @DecimalMax("2147483647") @Digits(integer = 10, fraction = 0) BigDecimal priceCents
    ) {
    }

    public record Listing(@NotNull ListingStatus listingStatus) {
    }

    public record Supply(
            @NotNull SupplyStatus supplyStatus,
            @JsonFormat(pattern = "uuuu-MM-dd HH:mm:ss", lenient = OptBoolean.FALSE) LocalDateTime limitedStartAt,
            @JsonFormat(pattern = "uuuu-MM-dd HH:mm:ss", lenient = OptBoolean.FALSE) LocalDateTime limitedEndAt
    ) {
    }

    public record Price(
            @NotNull @Positive @DecimalMax("2147483647") @Digits(integer = 10, fraction = 0) BigDecimal newPriceCents
    ) {
    }
}
