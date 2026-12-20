package com.shiyu.ai.knowledge.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.TenantEntity;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeAuditLogBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * knowledge_audit_log 表映射：空间内资源（resource_type/resource_id）的操作审计，action 为动作编码、detail_json 存操作明细；租户与审计字段由 TenantEntity 提供。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
@Table("knowledge_audit_log")
@AutoMapper(target = KnowledgeAuditLogBO.class, reverseConvertGenerate = true)
public class KnowledgeAuditLogDO extends TenantEntity {

    /**
     * 主键标识，自增生成。
     */
    @Id(keyType = KeyType.Auto)
    private Long id;

    /**
     * 操作发生的知识空间标识。
     */
    private Long spaceId;
    /**
     * 被操作资源类型编码。
     */
    private String resourceType;
    /**
     * 被操作资源标识。
     */
    private Long resourceId;
    /**
     * 操作动作编码。
     */
    private String action;
    /**
     * 操作明细，JSON 文本。
     */
    private String detailJson;
}
