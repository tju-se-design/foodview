package com.foodview.cocreation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.foodview.cocreation.entity.WantVoteEntity;
import com.foodview.cocreation.vo.WantVoteVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WantVoteMapper extends BaseMapper<WantVoteEntity> {
    WantVoteVO summary(@Param("archiveId") long archiveId, @Param("studentId") Long studentId);
}
