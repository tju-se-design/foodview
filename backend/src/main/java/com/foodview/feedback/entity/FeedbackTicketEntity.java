package com.foodview.feedback.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("feedback_ticket")
public class FeedbackTicketEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long reviewId;
    private Long stallDishId;
    private Long stallId;
    private Long canteenId;
    private Long authorId;
    private String problemTypes;
    private LocalDateTime submittedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
