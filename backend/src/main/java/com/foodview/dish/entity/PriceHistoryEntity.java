package com.foodview.dish.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("price_history")
public class PriceHistoryEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long stallDishId;
    private Integer oldPriceCents;
    private Integer newPriceCents;
    private Long operatorId;
    private LocalDateTime changedAt;
}
