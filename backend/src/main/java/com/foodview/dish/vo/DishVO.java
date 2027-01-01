package com.foodview.dish.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.foodview.feedback.vo.ReviewVO;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record DishVO(
        Long stallDishId, Long dishArchiveId, Long stallId, Long canteenId,
        String dishName, String category, String description, String canteenName, String stallName,
        String floorLocation, Integer priceCents, String supplyStatus, String listingStatus,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime limitedStartAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime limitedEndAt,
        @JsonIgnore LocalDate lastSuppliedOn
) {

    public record Rated(@JsonUnwrapped DishVO dish, ReviewVO.Scores avgScores) {
    }

    public record Archive(Long id, String dishName, String category) {
    }
}
