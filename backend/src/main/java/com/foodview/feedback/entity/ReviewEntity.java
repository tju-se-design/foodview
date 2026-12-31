package com.foodview.feedback.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("review")
public class ReviewEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    private Long stallDishId;
    private Long dishArchiveId;
    private LocalDate reviewDate;
    private Integer tasteScore;
    private Integer priceScore;
    private Integer portionScore;
    private Integer supplyScore;
    private Integer hygieneScore;
    private String content;
    private String problemTypes;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
