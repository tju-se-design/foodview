package com.foodview.shop.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.foodview.shop.entity.StallEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface StallMapper extends BaseMapper<StallEntity> {

    String findStatusForUpdate(@Param("id") Long id);
}
