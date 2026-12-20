package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;
import com.shiyu.ai.knowledge.implementation.domain.DocumentRelationType;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 文档与文档之间的有向关系：源文档以引用、取代、衍生、翻译、重复或相关
 * 等方式指向目标文档；与文档—知识点关联 KnowledgeDocRelationBO 区分。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class KnowledgeDocumentRelationBO extends TenantModel {
    /**
     * 序列化版本标识。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 关系主键。
     */
    private Long id;
    /**
     * 所属知识空间标识。
     */
    private Long spaceId;
    /**
     * 源文档标识，关系的发出端。
     */
    private Long sourceDocumentId;
    /**
     * 目标文档标识，关系的指向端。
     */
    private Long targetDocumentId;
    /**
     * 关系类型：REFERENCES、SUPERSEDES、DERIVED_FROM、TRANSLATION_OF、DUPLICATE_OF 或 RELATED_TO。
     */
    private DocumentRelationType relationType;
}
