package com.foodview.dish.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.foodview.dish.dto.DishDTO;
import com.foodview.dish.entity.StallDishEntity;
import com.foodview.dish.vo.DishVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface StallDishMapper extends BaseMapper<StallDishEntity> {

    List<DishVO> search(Page<DishVO> page, @Param("filter") DishDTO.SearchFilter filter);

    DishVO findPublicDish(@Param("id") Long id);

    List<DishVO> listStallDishes(@Param("stallId") Long stallId);

    StallDishEntity findForUpdate(@Param("id") Long id);
}
