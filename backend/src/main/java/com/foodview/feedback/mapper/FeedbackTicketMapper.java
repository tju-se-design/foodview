package com.foodview.feedback.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.foodview.feedback.dto.ReviewDTO.TicketStatus;
import com.foodview.feedback.entity.FeedbackTicketEntity;
import com.foodview.feedback.vo.ReviewVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface FeedbackTicketMapper extends BaseMapper<FeedbackTicketEntity> {

    List<ReviewVO.TicketRow> listMine(Page<ReviewVO.TicketRow> page, @Param("authorId") Long authorId,
                                    @Param("status") TicketStatus status);
}
