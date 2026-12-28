package com.foodview.cocreation.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("want_vote")
public class WantVoteEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long studentId;
    private Long dishArchiveId;
    private LocalDateTime createdAt;
}
