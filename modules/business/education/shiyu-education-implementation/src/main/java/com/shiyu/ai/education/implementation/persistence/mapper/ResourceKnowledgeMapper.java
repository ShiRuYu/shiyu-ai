package com.shiyu.ai.education.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.education.implementation.persistence.dataobject.ResourceKnowledgeDO;

import org.apache.ibatis.annotations.Mapper;

/**
 * {@code edu_resource_knowledge} 的 MyBatis-Flex Mapper，操作 ResourceKnowledgeDO，走 agent 数据源。
 * 未声明自定义 SQL，增删改查与条件查询均由 BaseMapperFlex 提供，租户条件由调用方在 QueryWrapper 中显式添加。
 * 由 RecommendationServiceImpl 直接查询，按知识点匹配推荐资源。
 */
@Mapper
@UseDataSource("agent")
public interface ResourceKnowledgeMapper extends BaseMapperFlex<ResourceKnowledgeDO> {}
