package com.foodview.account.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("account")
public class AccountEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String accountType;

    private String role;

    private String wechatOpenid;

    private String username;

    private String passwordHash;

    private Boolean mustChangePassword;

    private String nickname;

    private Long boundCanteenId;

    private Long boundStallId;

    private String status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
