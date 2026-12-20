package com.shiyu.ai.knowledge.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import org.apache.ibatis.annotations.Mapper;

import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDifficultyScaleLevelDO;



/**
 * knowledge_difficulty_scale_level 的映射器（agent 数据源，继承 MyBatis-Flex BaseMapperFlex）；仅用通用增删查，无自定义 SQL。
 */
@Mapper
@UseDataSource("agent")
public interface KnowledgeDifficultyScaleLevelMapper
        extends BaseMapperFlex<KnowledgeDifficultyScaleLevelDO> {}
