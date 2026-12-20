package com.shiyu.ai.model.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.model.implementation.persistence.dataobject.AiPlatformDO;

import org.apache.ibatis.annotations.Mapper;

/**
 * model_ai_platform 表的 MyBatis-Flex Mapper，使用 agent 数据源，通用增删改查由 BaseMapperFlex 提供。
 */
@Mapper
@UseDataSource("agent")
public interface AiPlatformMapper extends BaseMapperFlex<AiPlatformDO> {}
