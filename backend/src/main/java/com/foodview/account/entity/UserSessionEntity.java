package com.foodview.account.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("user_session")
public class UserSessionEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long accountId;

    private String jti;

    private String clientType;

    private LocalDateTime issuedAt;

    private LocalDateTime expiredAt;

    private LocalDateTime revokedAt;

    private LocalDateTime createdAt;
}
