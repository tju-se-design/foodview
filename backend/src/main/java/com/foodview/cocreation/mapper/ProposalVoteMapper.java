package com.foodview.cocreation.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.foodview.cocreation.entity.ProposalVoteEntity;
import com.foodview.cocreation.vo.ProposalVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ProposalVoteMapper extends BaseMapper<ProposalVoteEntity> {
    List<ProposalVO> approved(Page<ProposalVO> page, @Param("viewer") Long viewer,
                              @Param("byVotes") boolean byVotes);

    String lockStatus(@Param("id") long id);
}
