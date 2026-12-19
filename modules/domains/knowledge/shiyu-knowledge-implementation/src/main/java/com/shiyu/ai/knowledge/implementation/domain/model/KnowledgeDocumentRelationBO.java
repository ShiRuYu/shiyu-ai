package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;
import com.shiyu.ai.knowledge.implementation.domain.DocumentRelationType;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 表示 知识 文档 关系 领域对象的业务状态和属性。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class KnowledgeDocumentRelationBO extends TenantModel {
    /**
     * serialVersionUID 属性，保存当前对象中的业务数据或协作依赖。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 标识，表示当前对象中的对应属性。
     */
    private Long id;
    /**
     * spaceId 属性，保存当前对象中的业务数据或协作依赖。
     */
    private Long spaceId;
    /**
     * sourceDocumentId 属性，保存当前对象中的业务数据或协作依赖。
     */
    private Long sourceDocumentId;
    /**
     * targetDocumentId 属性，保存当前对象中的业务数据或协作依赖。
     */
    private Long targetDocumentId;
    /**
     * relationType 属性，保存当前对象中的业务数据或协作依赖。
     */
    private DocumentRelationType relationType;
}
