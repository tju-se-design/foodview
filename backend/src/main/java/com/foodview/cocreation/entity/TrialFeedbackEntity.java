package com.foodview.cocreation.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("trial_feedback")
public class TrialFeedbackEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long trialSupplyId;
    private Long studentId;
    private Integer tasteScore;
    private Integer priceScore;
    private Integer portionScore;
    private Integer supplyScore;
    private Integer hygieneScore;
    private Boolean wantPromote;
    private String comment;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
