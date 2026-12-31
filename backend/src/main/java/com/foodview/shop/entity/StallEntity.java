package com.foodview.shop.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("stall")
public class StallEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long canteenId;
    private String name;
    private String floorLocation;
    private String openHours;
    private String status;
}
