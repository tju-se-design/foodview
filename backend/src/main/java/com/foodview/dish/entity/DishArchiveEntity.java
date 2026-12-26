package com.foodview.dish.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("dish_archive")
public class DishArchiveEntity {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String dishName;
    private String category;
    private String description;
    private String status;
    private Long mergedIntoId;
}
