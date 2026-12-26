package com.foodview.account.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.foodview.account.entity.UserSessionEntity;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserSessionMapper extends BaseMapper<UserSessionEntity> {
}
