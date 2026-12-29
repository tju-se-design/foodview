package com.foodview.feedback.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.foodview.feedback.entity.ReviewEntity;
import com.foodview.feedback.vo.ReviewVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

@Mapper
public interface ReviewMapper extends BaseMapper<ReviewEntity> {

    List<ReviewVO.PublicReview> listPublic(Page<ReviewVO.PublicReview> page, @Param("stallDishId") Long stallDishId);

    List<ReviewVO.ArchiveScores> summarizeArchives(@Param("archiveIds") Collection<Long> archiveIds);
}
