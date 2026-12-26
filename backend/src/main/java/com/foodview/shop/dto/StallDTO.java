package com.foodview.shop.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public final class StallDTO {

    private StallDTO() {
    }

    public enum Status {
        ACTIVE, INACTIVE
    }

    public record Create(
            @NotNull @Positive Long canteenId,
            @NotBlank @Size(max = 64) String name,
            @Size(max = 64) String floorLocation,
            @Size(max = 128) String openHours
    ) {
    }

    public record Update(
            @NotBlank @Size(max = 64) String name,
            @Size(max = 64) String floorLocation,
            @Size(max = 128) String openHours,
            @NotNull Status status
    ) {
    }
}
