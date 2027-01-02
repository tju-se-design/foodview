package com.foodview.cocreation.vo;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

public record TrialVO(Long trialId, Long stallDishId, String status, String description,
                      @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startAt,
                      @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime endAt,
                      boolean acceptingFeedback) {}
