package com.shiyu.ai.knowledge.implementation.persistence.repository;

import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeAuditLogBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeEvaluationCaseBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeReviewRecordBO;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeAuditLogDO;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeEvaluationCaseDO;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeReviewRecordDO;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeAuditLogMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeEvaluationCaseMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeReviewRecordMapper;

/**
 * 记录类聚合的持久化操作（评审记录、审计日志、评测用例，均为只增 / 分页查询为主）。
 */
final class EnterpriseRecordStore extends KnowledgeEnterpriseRepositorySupport {

    private final KnowledgeReviewRecordMapper reviewMapper;
    private final KnowledgeAuditLogMapper auditMapper;
    private final KnowledgeEvaluationCaseMapper evaluationMapper;

    EnterpriseRecordStore(KnowledgeReviewRecordMapper reviewMapper, KnowledgeAuditLogMapper auditMapper, KnowledgeEvaluationCaseMapper evaluationMapper) {
        this.reviewMapper = reviewMapper;
        this.auditMapper = auditMapper;
        this.evaluationMapper = evaluationMapper;
    }

    public void insertReview(TenantId tenantId, KnowledgeReviewRecordBO review) {
        requireTenant(tenantId);
        if (review == null) throw new IllegalArgumentException("review must not be null");
        review.setTenantId(tenantId.value());
        KnowledgeReviewRecordDO data =
                MapstructUtils.convert(review, KnowledgeReviewRecordDO.class);
        requireAffected(reviewMapper.insert(data), "insert knowledge review");
        review.setId(data.getId());
    }

    public void insertAudit(TenantId tenantId, KnowledgeAuditLogBO audit) {
        requireTenant(tenantId);
        if (audit == null) throw new IllegalArgumentException("audit must not be null");
        audit.setTenantId(tenantId.value());
        KnowledgeAuditLogDO data = MapstructUtils.convert(audit, KnowledgeAuditLogDO.class);
        requireAffected(auditMapper.insert(data), "insert knowledge audit log");
        audit.setId(data.getId());
    }

    public PageData<KnowledgeAuditLogBO> pageAudit(
            TenantId tenantId, int pageNum, int pageSize, Long spaceId) {
        requireTenant(tenantId);
        QueryWrapper query =
                QueryWrapper.create()
                        .eq(KnowledgeAuditLogDO::getTenantId, tenantId.value())
                        .eq(KnowledgeAuditLogDO::getDelFlag, 0);
        if (spaceId != null) {
            query.eq(KnowledgeAuditLogDO::getSpaceId, spaceId);
        }
        Page<KnowledgeAuditLogDO> page =
                auditMapper.paginate(
                        pageNum, pageSize, query.orderBy(KnowledgeAuditLogDO::getId, false));
        return new PageData<>(
                MapstructUtils.convert(page.getRecords(), KnowledgeAuditLogBO.class),
                page.getTotalRow());
    }

    public KnowledgeEvaluationCaseBO insertEvaluation(
            TenantId tenantId, KnowledgeEvaluationCaseBO evaluation) {
        requireTenant(tenantId);
        evaluation.setTenantId(tenantId.value());
        KnowledgeEvaluationCaseDO data =
                MapstructUtils.convert(evaluation, KnowledgeEvaluationCaseDO.class);
        requireAffected(evaluationMapper.insert(data), "insert knowledge evaluation case");
        evaluation.setId(data.getId());
        return evaluation;
    }

    public PageData<KnowledgeEvaluationCaseBO> pageEvaluations(
            TenantId tenantId, int pageNum, int pageSize, Long spaceId) {
        requireTenant(tenantId);
        Page<KnowledgeEvaluationCaseDO> page =
                evaluationMapper.paginate(
                        pageNum,
                        pageSize,
                        QueryWrapper.create()
                                .eq(KnowledgeEvaluationCaseDO::getTenantId, tenantId.value())
                                .eq(KnowledgeEvaluationCaseDO::getSpaceId, spaceId)
                                .eq(KnowledgeEvaluationCaseDO::getDelFlag, 0)
                                .orderBy(KnowledgeEvaluationCaseDO::getId, false));
        return new PageData<>(
                MapstructUtils.convert(page.getRecords(), KnowledgeEvaluationCaseBO.class),
                page.getTotalRow());
    }

    public KnowledgeEvaluationCaseBO findEvaluation(TenantId tenantId, Long id) {
        requireTenant(tenantId);
        return MapstructUtils.convert(
                evaluationMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeEvaluationCaseDO::getTenantId, tenantId.value())
                                .eq(KnowledgeEvaluationCaseDO::getId, id)
                                .eq(KnowledgeEvaluationCaseDO::getDelFlag, 0)),
                KnowledgeEvaluationCaseBO.class);
    }

    public void deleteEvaluation(TenantId tenantId, Long id) {
        requireTenant(tenantId);
        requireAffected(
                evaluationMapper.deleteByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeEvaluationCaseDO::getTenantId, tenantId.value())
                                .eq(KnowledgeEvaluationCaseDO::getId, id)),
                "delete knowledge evaluation case");
    }
}
