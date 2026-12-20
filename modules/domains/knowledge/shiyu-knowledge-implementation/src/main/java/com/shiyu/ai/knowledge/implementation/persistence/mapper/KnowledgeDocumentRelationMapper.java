package com.shiyu.ai.knowledge.implementation.persistence.mapper;

import com.mybatisflex.annotation.UseDataSource;
import com.mybatisflex.core.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDocumentRelationDO;



/**
 * knowledge_document_relation 的映射器（agent 数据源，继承 MyBatis-Plus BaseMapper）；仅用通用增删查，无自定义 SQL。
 */
@Mapper
@UseDataSource("agent")
public interface KnowledgeDocumentRelationMapper extends BaseMapper<KnowledgeDocumentRelationDO> {}
