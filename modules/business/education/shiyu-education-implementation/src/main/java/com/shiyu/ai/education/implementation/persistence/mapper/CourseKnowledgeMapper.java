package com.shiyu.ai.education.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.education.implementation.persistence.dataobject.CourseKnowledgeDO;

import org.apache.ibatis.annotations.Mapper;

/**
 * {@code edu_course_knowledge} 的 MyBatis-Flex Mapper，操作 CourseKnowledgeDO，走 agent 数据源。
 * 未声明自定义 SQL，增删改查与条件查询均由 BaseMapperFlex 提供，租户条件由调用方在 QueryWrapper 中显式添加。
 */
@Mapper
@UseDataSource("agent")
public interface CourseKnowledgeMapper extends BaseMapperFlex<CourseKnowledgeDO> {}
