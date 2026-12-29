package com.foodview.shop.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.foodview.shop.entity.CanteenEntity;
import com.foodview.shop.vo.ShopVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface CanteenMapper extends BaseMapper<CanteenEntity> {

    List<ShopVO.Canteen> findCanteens(@Param("id") Long id);

    List<ShopVO.CategoryCount> countByCategory(@Param("canteenId") Long canteenId);

    List<ShopVO.PriceBand> countByPriceBand(@Param("canteenId") Long canteenId);

    Long lockById(@Param("id") Long id);

    void refreshPriceRange(@Param("id") Long id);
}
