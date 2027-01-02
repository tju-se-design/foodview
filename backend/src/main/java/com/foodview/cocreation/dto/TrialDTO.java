package com.foodview.cocreation.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.OptBoolean;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.LocalDateTime;

public final class TrialDTO {
    private TrialDTO() {}

    public record Create(@NotNull @Positive Long stallDishId,
                         @NotNull @JsonFormat(pattern = "uuuu-MM-dd HH:mm:ss", lenient = OptBoolean.FALSE)
                         LocalDateTime startAt,
                         @NotNull @JsonFormat(pattern = "uuuu-MM-dd HH:mm:ss", lenient = OptBoolean.FALSE)
                         LocalDateTime endAt,
                         String description) {}

    public record Feedback(@NotNull @Min(1) @Max(5) Integer tasteScore,
                           @NotNull @Min(1) @Max(5) Integer priceScore,
                           @NotNull @Min(1) @Max(5) Integer portionScore,
                           @NotNull @Min(1) @Max(5) Integer supplyScore,
                           @NotNull @Min(1) @Max(5) Integer hygieneScore,
                           @NotNull Boolean wantPromote, String comment) {}
}
