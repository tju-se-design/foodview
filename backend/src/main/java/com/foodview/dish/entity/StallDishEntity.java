package com.foodview.dish.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("stall_dish")
public class StallDishEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long stallId;
    private Long dishArchiveId;
    private Integer priceCents;
    private String supplyStatus;
    private String listingStatus;
    private LocalDateTime limitedStartAt;
    private LocalDateTime limitedEndAt;
    private LocalDate lastSuppliedOn;
    private Integer version;
}
