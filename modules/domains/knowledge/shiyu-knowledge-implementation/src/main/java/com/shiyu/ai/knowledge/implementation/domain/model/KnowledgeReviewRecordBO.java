package com.shiyu.ai.knowledge.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 文档审核记录：某文档版本的一次审核动作及其审核意见，
 * 审核人等信息继承自 TenantModel 的审计字段。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@SuppressWarnings("serial")
public class KnowledgeReviewRecordBO extends TenantModel {
    /**
     * 审核记录主键。
     */
    private Long id;
    /**
     * 被审核文档标识。
     */
    private Long documentId;
    /**
     * 被审核的文档版本标识。
     */
    private Long versionId;
    /**
     * 审核动作编码，如通过、驳回。
     */
    private String action;
    /**
     * 审核意见文本。
     */
    private String commentText;
}
