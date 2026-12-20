package com.shiyu.ai.education.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.education.implementation.persistence.dataobject.QuestionKnowledgeDO;

import org.apache.ibatis.annotations.Mapper;

/**
 * {@code edu_question_knowledge} 的 MyBatis-Flex Mapper，操作 QuestionKnowledgeDO，走 agent 数据源。
 * 未声明自定义 SQL，增删改查与条件查询均由 BaseMapperFlex 提供，租户条件由调用方在 QueryWrapper 中显式添加。
 * 由 QuestionRepositoryImpl 用于按知识点找题与确定题目主知识点。
 */
@Mapper
@UseDataSource("agent")
public interface QuestionKnowledgeMapper extends BaseMapperFlex<QuestionKnowledgeDO> {}
