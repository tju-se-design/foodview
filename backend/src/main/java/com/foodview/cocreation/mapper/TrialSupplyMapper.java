package com.foodview.cocreation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.foodview.cocreation.entity.TrialSupplyEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface TrialSupplyMapper extends BaseMapper<TrialSupplyEntity> {
    @Select("SELECT * FROM trial_supply WHERE id=#{id} FOR UPDATE")
    TrialSupplyEntity lock(Long id);

    @Select("SELECT * FROM trial_supply WHERE stall_dish_id=#{id} AND status='IN_PROGRESS'")
    TrialSupplyEntity current(Long id);

    @Select("SELECT id FROM trial_supply WHERE status='IN_PROGRESS' AND end_at <= #{now} ORDER BY end_at, id")
    List<Long> due(LocalDateTime now);
}
