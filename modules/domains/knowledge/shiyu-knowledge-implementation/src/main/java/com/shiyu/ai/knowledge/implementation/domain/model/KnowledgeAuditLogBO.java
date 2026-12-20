package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 知识审计日志记录：某次操作作用于哪个空间的哪类资源、执行了什么动作，
 * 操作明细以 JSON 文本保存在 detailJson；租户标识继承自 TenantModel。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
public class KnowledgeAuditLogBO extends TenantModel {
    /**
     * 审计日志主键。
     */
    private Long id;
    /**
     * 操作发生的知识空间标识。
     */
    private Long spaceId;
    /**
     * 被操作资源的类型编码，如文档、知识点、知识空间。
     */
    private String resourceType;
    /**
     * 被操作资源的标识。
     */
    private Long resourceId;
    /**
     * 操作动作编码，如创建、更新、删除、发布。
     */
    private String action;
    /**
     * 操作明细的 JSON 文本，如变更前后的关键字段。
     */
    private String detailJson;
}
