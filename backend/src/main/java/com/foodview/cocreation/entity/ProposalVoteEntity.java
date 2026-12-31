package com.foodview.cocreation.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("proposal_vote")
public class ProposalVoteEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long proposalId;
    private Long studentId;
    private LocalDateTime createdAt;
}
