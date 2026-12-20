package com.shiyu.ai.education.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.shiyu.ai.common.mybatis.mapper.BaseMapperFlex;
import com.shiyu.ai.education.implementation.persistence.dataobject.ExamQuestionDO;

import org.apache.ibatis.annotations.Mapper;

/**
 * {@code edu_exam_question} 的 MyBatis-Flex Mapper，操作 ExamQuestionDO，走 agent 数据源。
 * 未声明自定义 SQL，增删改查与条件查询均由 BaseMapperFlex 提供，租户条件由调用方在 QueryWrapper 中显式添加。
 * 考试编排的读写由 ExamTakingRepositoryImpl 经本 Mapper 完成。
 */
@Mapper
@UseDataSource("agent")
public interface ExamQuestionMapper extends BaseMapperFlex<ExamQuestionDO> {}
