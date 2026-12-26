package com.foodview.dish.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.foodview.dish.entity.DishArchiveEntity;
import com.foodview.dish.vo.DishVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface DishArchiveMapper extends BaseMapper<DishArchiveEntity> {

    List<DishVO.Archive> findActiveByName(Page<DishVO.Archive> page, @Param("keyword") String keyword);
}
