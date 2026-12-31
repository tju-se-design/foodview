package com.foodview.shop.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("canteen")
public class CanteenEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    private String location;
    private String openHours;
    private String description;
    private Integer minPriceCents;
    private Integer maxPriceCents;
    private String status;
}
