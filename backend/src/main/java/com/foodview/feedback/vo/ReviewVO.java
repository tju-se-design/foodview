package com.foodview.feedback.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.foodview.feedback.dto.ReviewDTO.ProblemType;
import com.foodview.feedback.dto.ReviewDTO.TicketStatus;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public final class ReviewVO {

    private ReviewVO() {
    }

    public record Created(Long reviewId, Long ticketId, TicketStatus ticketStatus,
                          @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime submittedAt) {
    }

    public record PublicReview(String authorNickname, Integer tasteScore, Integer priceScore, Integer portionScore,
                               Integer supplyScore, Integer hygieneScore, String content, Boolean isEdited,
                               @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt) {
    }

    public record MyTicket(Long ticketId, Long reviewId, Long stallDishId, Long stallId, Long canteenId,
                           String dishName, String stallName, String canteenName, List<ProblemType> problemTypes,
                           TicketStatus status,
                           @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime submittedAt) {
    }

    public record TicketRow(Long ticketId, Long reviewId, Long stallDishId, Long stallId, Long canteenId,
                            String dishName, String stallName, String canteenName, String problemTypes,
                            TicketStatus status, LocalDateTime submittedAt) {
    }

    public record Scores(BigDecimal taste, BigDecimal price, BigDecimal portion, BigDecimal supply, BigDecimal hygiene) {
    }

    public record ArchiveScores(Long dishArchiveId, BigDecimal taste, BigDecimal price, BigDecimal portion,
                                BigDecimal supply, BigDecimal hygiene) {
        public Scores scores() {
            return new Scores(taste, price, portion, supply, hygiene);
        }
    }
}
