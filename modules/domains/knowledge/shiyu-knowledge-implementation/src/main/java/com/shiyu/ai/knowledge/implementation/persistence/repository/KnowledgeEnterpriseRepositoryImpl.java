package com.shiyu.ai.knowledge.implementation.persistence.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.DocumentParseStatus;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStatus;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeAuditLogBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentVersionBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeEvaluationCaseBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeIngestionJobBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeReviewRecordBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeSpaceMemberBO;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeAuditLogMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeDocumentMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeDocumentVersionMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeEvaluationCaseMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeIngestionJobMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeReviewRecordMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeSpaceMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeSpaceMemberMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 企业知识仓储的统一实现，同时实现空间、文档版本、摄取任务、索引重建与记录五个窄端口。
 *
 * <p>门面：按聚合拆分到 {@link EnterpriseSpaceStore}、
 * {@link EnterpriseDocumentVersionStore}、{@link EnterpriseIngestionJobStore}、
 * {@link EnterpriseIndexRebuildStore}、{@link EnterpriseRecordStore}，
 * 本类只保留构造与委托，事务边界仍标注在本类方法上。
 */
@Repository
public class KnowledgeEnterpriseRepositoryImpl
        implements com.shiyu.ai.knowledge.implementation.domain.port.repository
                        .KnowledgeSpaceRepository,
                com.shiyu.ai.knowledge.implementation.domain.port.repository
                        .KnowledgeDocumentVersionRepository,
                com.shiyu.ai.knowledge.implementation.domain.port.repository
                        .KnowledgeIngestionJobRepository,
                com.shiyu.ai.knowledge.implementation.domain.port.repository
                        .KnowledgeIndexRebuildRepository,
                com.shiyu.ai.knowledge.implementation.domain.port.repository
                        .KnowledgeRecordRepository {

    /** 空间聚合仓储。 */
    private final EnterpriseSpaceStore spaceStore;
    /** 文档版本聚合仓储。 */
    private final EnterpriseDocumentVersionStore versionStore;
    /** 摄入任务聚合仓储。 */
    private final EnterpriseIngestionJobStore jobStore;
    /** 索引重建聚合仓储。 */
    private final EnterpriseIndexRebuildStore indexRebuildStore;
    /** 记录类聚合仓储（评审、审计、评测）。 */
    private final EnterpriseRecordStore recordStore;

    @Autowired
    public KnowledgeEnterpriseRepositoryImpl(
            KnowledgeSpaceMapper spaceMapper,
            KnowledgeSpaceMemberMapper memberMapper,
            KnowledgeDocumentVersionMapper versionMapper,
            KnowledgeDocumentMapper documentMapper,
            KnowledgeReviewRecordMapper reviewMapper,
            KnowledgeIngestionJobMapper jobMapper,
            KnowledgeAuditLogMapper auditMapper,
            KnowledgeEvaluationCaseMapper evaluationMapper) {
        this.spaceStore = new EnterpriseSpaceStore(spaceMapper, memberMapper);
        this.versionStore = new EnterpriseDocumentVersionStore(versionMapper);
        this.jobStore =
                new EnterpriseIngestionJobStore(jobMapper, documentMapper, versionMapper);
        this.indexRebuildStore =
                new EnterpriseIndexRebuildStore(spaceMapper, jobMapper, jobStore);
        this.recordStore =
                new EnterpriseRecordStore(reviewMapper, auditMapper, evaluationMapper);
    }

    /** 保留文档映射器引入前的构造方式，供仓库单元测试夹具使用。 */
    public KnowledgeEnterpriseRepositoryImpl(
            KnowledgeSpaceMapper spaceMapper,
            KnowledgeSpaceMemberMapper memberMapper,
            KnowledgeDocumentVersionMapper versionMapper,
            KnowledgeReviewRecordMapper reviewMapper,
            KnowledgeIngestionJobMapper jobMapper,
            KnowledgeAuditLogMapper auditMapper,
            KnowledgeEvaluationCaseMapper evaluationMapper) {
        this(
                spaceMapper,
                memberMapper,
                versionMapper,
                null,
                reviewMapper,
                jobMapper,
                auditMapper,
                evaluationMapper);
    }

    public KnowledgeSpaceBO findSpace(TenantId tenantId, Long id) {
        return spaceStore.findSpace(tenantId, id);
    }

    public KnowledgeSpaceBO findSpaceByTenant(TenantId tenantId, Long id) {
        return spaceStore.findSpaceByTenant(tenantId, id);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public Long claimIndexRebuildLease(TenantId tenantId, Long spaceId) {
        return indexRebuildStore.claimIndexRebuildLease(tenantId, spaceId);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public Long claimIndexRebuildLease(TenantId tenantId, Long spaceId, Long jobId) {
        return indexRebuildStore.claimIndexRebuildLease(tenantId, spaceId, jobId);
    }

    @Override
    public boolean heartbeatIndexRebuildLease(TenantId tenantId, Long spaceId, Long fencingVersion, LocalDateTime heartbeatTime) {
        return indexRebuildStore.heartbeatIndexRebuildLease(tenantId, spaceId, fencingVersion, heartbeatTime);
    }

    @Override
    public boolean activateIndexRebuild(TenantId tenantId, Long spaceId, Long fencingVersion, Long expectedActiveVersion, Long newActiveVersion) {
        return indexRebuildStore.activateIndexRebuild(tenantId, spaceId, fencingVersion, expectedActiveVersion, newActiveVersion);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public boolean activateIndexRebuild(TenantId tenantId, Long spaceId, Long fencingVersion, Long expectedActiveVersion, Long newActiveVersion, Long jobId, Long jobLockVersion) {
        return indexRebuildStore.activateIndexRebuild(tenantId, spaceId, fencingVersion, expectedActiveVersion, newActiveVersion, jobId, jobLockVersion);
    }

    @Override
    public boolean releaseIndexRebuildLease(TenantId tenantId, Long spaceId, Long fencingVersion, boolean succeeded) {
        return indexRebuildStore.releaseIndexRebuildLease(tenantId, spaceId, fencingVersion, succeeded);
    }

    public List<KnowledgeSpaceBO> findActiveSpacesByTenant(TenantId tenantId) {
        return spaceStore.findActiveSpacesByTenant(tenantId);
    }

    public List<KnowledgeSpaceBO> findAllActiveSpaces() {
        return spaceStore.findAllActiveSpaces();
    }

    public KnowledgeSpaceBO findSpaceByTenantAndCode(TenantId tenantId, String code) {
        return spaceStore.findSpaceByTenantAndCode(tenantId, code);
    }

    public PageData<KnowledgeSpaceBO> pageSpaces(int pageNum, int pageSize, String keyword) {
        return spaceStore.pageSpaces(pageNum, pageSize, keyword);
    }

    public PageData<KnowledgeSpaceBO> pageSpaces(int pageNum, int pageSize, String keyword, String domainCode) {
        return spaceStore.pageSpaces(pageNum, pageSize, keyword, domainCode);
    }

    public PageData<KnowledgeSpaceBO> pageSpacesByTenant(TenantId tenantId, int pageNum, int pageSize, String keyword, String domainCode) {
        return spaceStore.pageSpacesByTenant(tenantId, pageNum, pageSize, keyword, domainCode);
    }

    public PageData<KnowledgeSpaceBO> pageSpacesByTenant(TenantId tenantId, int pageNum, int pageSize, String keyword, String domainCode, Collection<Long> spaceIds) {
        return spaceStore.pageSpacesByTenant(tenantId, pageNum, pageSize, keyword, domainCode, spaceIds);
    }

    public List<Long> findVisibleSpaceIds(TenantId tenantId, Long userId, Long roleId, List<String> acceptedRoles) {
        return spaceStore.findVisibleSpaceIds(tenantId, userId, roleId, acceptedRoles);
    }

    public KnowledgeSpaceBO insertSpace(TenantId tenantId, KnowledgeSpaceBO space) {
        return spaceStore.insertSpace(tenantId, space);
    }

    public void updateSpace(TenantId tenantId, KnowledgeSpaceBO space) {
        spaceStore.updateSpace(tenantId, space);
    }

    public void deleteSpace(TenantId tenantId, Long id) {
        spaceStore.deleteSpace(tenantId, id);
    }

    public List<KnowledgeSpaceMemberBO> findMembers(TenantId tenantId, Long spaceId) {
        return spaceStore.findMembers(tenantId, spaceId);
    }

    public void replaceMembers(TenantId tenantId, Long spaceId, List<KnowledgeSpaceMemberBO> members) {
        spaceStore.replaceMembers(tenantId, spaceId, members);
    }

    public boolean hasMember(TenantId tenantId, Long spaceId, String principalType, Long principalId, List<String> acceptedRoles) {
        return spaceStore.hasMember(tenantId, spaceId, principalType, principalId, acceptedRoles);
    }

    public KnowledgeDocumentVersionBO findVersion(TenantId tenantId, Long id) {
        return versionStore.findVersion(tenantId, id);
    }

    public List<KnowledgeDocumentVersionBO> findVersions(TenantId tenantId, Long documentId) {
        return versionStore.findVersions(tenantId, documentId);
    }

    public int nextVersionNo(TenantId tenantId, Long documentId) {
        return versionStore.nextVersionNo(tenantId, documentId);
    }

    public KnowledgeDocumentVersionBO insertVersion(TenantId tenantId, KnowledgeDocumentVersionBO version) {
        return versionStore.insertVersion(tenantId, version);
    }

    public void updateVersion(TenantId tenantId, KnowledgeDocumentVersionBO version) {
        versionStore.updateVersion(tenantId, version);
    }

    public void insertReview(TenantId tenantId, KnowledgeReviewRecordBO review) {
        recordStore.insertReview(tenantId, review);
    }

    public KnowledgeIngestionJobBO findJob(TenantId tenantId, Long id) {
        return jobStore.findJob(tenantId, id);
    }

    public KnowledgeIngestionJobBO findJobByKey(TenantId tenantId, String jobKey) {
        return jobStore.findJobByKey(tenantId, jobKey);
    }

    public KnowledgeIngestionJobBO insertJob(TenantId tenantId, KnowledgeIngestionJobBO job) {
        return jobStore.insertJob(tenantId, job);
    }

    public void updateJob(TenantId tenantId, KnowledgeIngestionJobBO job) {
        jobStore.updateJob(tenantId, job);
    }

    @Override
    public KnowledgeIngestionJobBO claimIngestionJob(TenantId tenantId, Long jobId) {
        return jobStore.claimIngestionJob(tenantId, jobId);
    }

    @Override
    public boolean isIndexRebuildJobCurrent(TenantId tenantId, Long jobId, Long lockVersion) {
        return indexRebuildStore.isIndexRebuildJobCurrent(tenantId, jobId, lockVersion);
    }

    @Override
    public boolean beginIndexRebuildAttempt(TenantId tenantId, Long jobId, Long lockVersion) {
        return indexRebuildStore.beginIndexRebuildAttempt(tenantId, jobId, lockVersion);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public boolean cancelIndexRebuildJob(TenantId tenantId, KnowledgeIngestionJobBO job) {
        return indexRebuildStore.cancelIndexRebuildJob(tenantId, job);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public boolean recoverStaleIngestionJob(TenantId tenantId, KnowledgeIngestionJobBO job, LocalDateTime heartbeatBefore) {
        return jobStore.recoverStaleIngestionJob(tenantId, job, heartbeatBefore);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public boolean heartbeatIngestionJob(TenantId tenantId, Long jobId, Long lockVersion, LocalDateTime heartbeatTime) {
        return jobStore.heartbeatIngestionJob(tenantId, jobId, lockVersion, heartbeatTime);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public boolean updateClaimedIngestionJob(TenantId tenantId, KnowledgeIngestionJobBO job) {
        return jobStore.updateClaimedIngestionJob(tenantId, job);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public boolean failClaimedIngestion(
            TenantId tenantId, KnowledgeIngestionJobBO job, DocumentParseStatus documentParseStatus) {
        return jobStore.failClaimedIngestion(tenantId, job, documentParseStatus);
    }

    @Override
    public boolean cancelIngestionJob(TenantId tenantId, KnowledgeIngestionJobBO job) {
        return jobStore.cancelIngestionJob(tenantId, job);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public boolean completeClaimedIngestion(TenantId tenantId, KnowledgeIngestionJobBO job, KnowledgeDocumentVersionBO version, com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO document, String parsedTitle) {
        return jobStore.completeClaimedIngestion(tenantId, job, version, document, parsedTitle);
    }

    public PageData<KnowledgeIngestionJobBO> pageJobsByTenant(
            TenantId tenantId, int pageNum, int pageSize, Long spaceId, IngestionJobStatus status) {
        return jobStore.pageJobsByTenant(tenantId, pageNum, pageSize, spaceId, status);
    }

    public PageData<KnowledgeIngestionJobBO> pageJobsByVisibleSpaces(
            TenantId tenantId, int pageNum, int pageSize, Collection<Long> spaceIds, IngestionJobStatus status) {
        return jobStore.pageJobsByVisibleSpaces(tenantId, pageNum, pageSize, spaceIds, status);
    }

    public List<KnowledgeIngestionJobBO> pollPendingJobs(int limit) {
        return jobStore.pollPendingJobs(limit);
    }

    public List<KnowledgeIngestionJobBO> findStaleJobs(LocalDateTime heartbeatBefore) {
        return jobStore.findStaleJobs(heartbeatBefore);
    }

    @Override
    public List<KnowledgeIngestionJobBO> pollPendingIndexRebuildJobs(int limit) {
        return indexRebuildStore.pollPendingIndexRebuildJobs(limit);
    }

    @Override
    public KnowledgeIngestionJobBO claimIndexRebuildJob(TenantId tenantId, Long jobId) {
        return indexRebuildStore.claimIndexRebuildJob(tenantId, jobId);
    }

    @Override
    public List<KnowledgeIngestionJobBO> findStaleIndexRebuildJobs(LocalDateTime heartbeatBefore) {
        return indexRebuildStore.findStaleIndexRebuildJobs(heartbeatBefore);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public boolean recoverStaleIndexRebuildJob(TenantId tenantId, KnowledgeIngestionJobBO job, LocalDateTime heartbeatBefore) {
        return indexRebuildStore.recoverStaleIndexRebuildJob(tenantId, job, heartbeatBefore);
    }

    @Override
    public boolean heartbeatIndexRebuildJob(TenantId tenantId, Long jobId, Long lockVersion, LocalDateTime heartbeatTime) {
        return indexRebuildStore.heartbeatIndexRebuildJob(tenantId, jobId, lockVersion, heartbeatTime);
    }

    @Override
    public boolean updateIndexRebuildJob(TenantId tenantId, KnowledgeIngestionJobBO job) {
        return indexRebuildStore.updateIndexRebuildJob(tenantId, job);
    }

    public void insertAudit(TenantId tenantId, KnowledgeAuditLogBO audit) {
        recordStore.insertAudit(tenantId, audit);
    }

    public PageData<KnowledgeAuditLogBO> pageAudit(TenantId tenantId, int pageNum, int pageSize, Long spaceId) {
        return recordStore.pageAudit(tenantId, pageNum, pageSize, spaceId);
    }

    public KnowledgeEvaluationCaseBO insertEvaluation(TenantId tenantId, KnowledgeEvaluationCaseBO evaluation) {
        return recordStore.insertEvaluation(tenantId, evaluation);
    }

    public PageData<KnowledgeEvaluationCaseBO> pageEvaluations(TenantId tenantId, int pageNum, int pageSize, Long spaceId) {
        return recordStore.pageEvaluations(tenantId, pageNum, pageSize, spaceId);
    }

    public KnowledgeEvaluationCaseBO findEvaluation(TenantId tenantId, Long id) {
        return recordStore.findEvaluation(tenantId, id);
    }

    public void deleteEvaluation(TenantId tenantId, Long id) {
        recordStore.deleteEvaluation(tenantId, id);
    }
}
