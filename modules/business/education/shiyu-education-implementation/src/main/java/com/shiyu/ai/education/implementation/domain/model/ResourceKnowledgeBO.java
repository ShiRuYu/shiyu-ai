package com.shiyu.ai.education.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 资源与知识点的关联，sortOrder 决定同一知识点下资源的推荐顺序。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class ResourceKnowledgeBO extends TenantModel {

    /** 序列化版本标识。 */
    @Serial private static final long serialVersionUID = 1L;

    /** 资源。 */
    private Long resourceId;
    /** 知识点。 */
    private Long knowledgeId;
    /** 推荐顺序，升序排列。 */
    private Integer sortOrder;
}
