package com.shiyu.ai.knowledge.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.mybatisflex.core.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeChunkDO;



/**
 * vector_knowledge_chunk 的映射器（agent 数据源，继承 MyBatis-Plus BaseMapper）；仅用通用增删查，无自定义 SQL。
 */
@Mapper
@UseDataSource("agent")
public interface KnowledgeChunkMapper extends BaseMapper<KnowledgeChunkDO> {}
