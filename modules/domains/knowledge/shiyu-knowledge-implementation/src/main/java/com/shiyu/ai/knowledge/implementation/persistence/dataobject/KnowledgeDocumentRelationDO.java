package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentRelationBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * knowledge_document_relation 表映射：文档间有向关联，source_document_id 指向 target_document_id，relation_type 区分关联种类。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("knowledge_document_relation")
@AutoMapper(target = KnowledgeDocumentRelationBO.class, reverseConvertGenerate = true)
public class KnowledgeDocumentRelationDO extends TenantEntity {
    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 主键标识，自增生成。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 所属知识空间标识。
     */
    private Long spaceId;
    /**
     * 源文档标识。
     */
    private Long sourceDocumentId;
    /**
     * 目标文档标识。
     */
    private Long targetDocumentId;
    /**
     * 关系类型编码。
     */
    private String relationType;
}
