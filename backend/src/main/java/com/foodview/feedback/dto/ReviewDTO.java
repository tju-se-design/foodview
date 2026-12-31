package com.foodview.feedback.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public record ReviewDTO(
        @NotNull @Positive Long stallDishId,
        @NotNull @DecimalMin("1") @DecimalMax("5") @Digits(integer = 1, fraction = 0) BigDecimal tasteScore,
        @NotNull @DecimalMin("1") @DecimalMax("5") @Digits(integer = 1, fraction = 0) BigDecimal priceScore,
        @NotNull @DecimalMin("1") @DecimalMax("5") @Digits(integer = 1, fraction = 0) BigDecimal portionScore,
        @NotNull @DecimalMin("1") @DecimalMax("5") @Digits(integer = 1, fraction = 0) BigDecimal supplyScore,
        @NotNull @DecimalMin("1") @DecimalMax("5") @Digits(integer = 1, fraction = 0) BigDecimal hygieneScore,
        String content,
        @Size(max = 6) List<@NotNull ProblemType> problemTypes
) {
    public enum ProblemType {
        FOREIGN_OBJECT, PORTION_LESS, PRICE_ABNORMAL, LONG_QUEUE, HYGIENE, OTHER
    }

    public enum TicketStatus {
        PENDING, ACCEPTED, PROCESSING, REPLIED, CLOSED, REJECTED
    }
}
