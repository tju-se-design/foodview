package com.foodview.cocreation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.foodview.cocreation.entity.DishProposalEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface DishProposalMapper extends BaseMapper<DishProposalEntity> {
    int auditPending(@Param("id") Long id, @Param("operatorId") Long operatorId,
                     @Param("decision") String decision, @Param("reason") String reason);
}
