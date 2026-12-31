package com.foodview.cocreation.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("trial_supply")
public class TrialSupplyEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long stallDishId;
    private Long dishArchiveId;
    private Long creatorId;
    private LocalDateTime startAt;
    private LocalDateTime endAt;
    private String description;
    private String status;
    private LocalDateTime endedAt;
    private LocalDateTime promotedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
