package com.foodview.cocreation.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("dish_proposal")
public class DishProposalEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    private Long expectedStallId;
    private String proposedName;
    private String description;
    private String reviewStatus;
    private String rejectReason;
    private Long auditorId;
    private LocalDateTime auditedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
