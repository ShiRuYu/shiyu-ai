package com.shiyu.ai.knowledge.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeAuditLogBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeEvaluationCaseBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeReviewRecordBO;

/**
 * 知识评审、审计与评测记录的持久化端口。
 */
public interface KnowledgeRecordRepository {
    /** 插入文档评审记录。 */
    void insertReview(TenantId tenantId, KnowledgeReviewRecordBO review);

    /** 插入知识审计日志。 */
    void insertAudit(TenantId tenantId, KnowledgeAuditLogBO audit);

    /** 分页查询租户下的审计日志，可按空间过滤。 */
    PageData<KnowledgeAuditLogBO> pageAudit(
            TenantId tenantId, int pageNum, int pageSize, Long spaceId);

    /** 插入评测用例并返回带生成标识的用例。 */
    KnowledgeEvaluationCaseBO insertEvaluation(
            TenantId tenantId, KnowledgeEvaluationCaseBO evaluation);

    /** 分页查询租户下的评测用例，可按空间过滤。 */
    PageData<KnowledgeEvaluationCaseBO> pageEvaluations(
            TenantId tenantId, int pageNum, int pageSize, Long spaceId);

    /** 按标识查询评测用例，不存在时返回 null。 */
    KnowledgeEvaluationCaseBO findEvaluation(TenantId tenantId, Long id);

    /** 删除租户下的指定评测用例。 */
    void deleteEvaluation(TenantId tenantId, Long id);
}
