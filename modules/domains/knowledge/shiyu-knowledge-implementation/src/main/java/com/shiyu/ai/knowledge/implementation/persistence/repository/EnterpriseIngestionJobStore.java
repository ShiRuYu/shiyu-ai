package com.shiyu.ai.knowledge.implementation.persistence.repository;

import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.common.mybatis.tenant.TenantQueryExecutor;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.DocumentParseStatus;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStage;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStatus;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentVersionBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeIngestionJobBO;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDocumentDO;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDocumentVersionDO;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeIngestionJobDO;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeDocumentMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeDocumentVersionMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeIngestionJobMapper;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 文档摄入任务聚合的持久化操作；完成 / 失败 / 恢复路径会同步更新文档与版本状态。
 */
final class EnterpriseIngestionJobStore extends KnowledgeEnterpriseRepositorySupport {

    private final KnowledgeIngestionJobMapper jobMapper;
    private final KnowledgeDocumentMapper documentMapper;
    private final KnowledgeDocumentVersionMapper versionMapper;

    EnterpriseIngestionJobStore(KnowledgeIngestionJobMapper jobMapper, KnowledgeDocumentMapper documentMapper, KnowledgeDocumentVersionMapper versionMapper) {
        this.jobMapper = jobMapper;
        this.documentMapper = documentMapper;
        this.versionMapper = versionMapper;
    }

    public KnowledgeIngestionJobBO findJob(TenantId tenantId, Long id) {
        requireTenant(tenantId);
        return MapstructUtils.convert(
                jobMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getId, id)
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0)),
                KnowledgeIngestionJobBO.class);
    }

    public KnowledgeIngestionJobBO findJobByKey(TenantId tenantId, String jobKey) {
        requireTenant(tenantId);
        return MapstructUtils.convert(
                jobMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getJobKey, jobKey)
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0)),
                KnowledgeIngestionJobBO.class);
    }

    public KnowledgeIngestionJobBO insertJob(TenantId tenantId, KnowledgeIngestionJobBO job) {
        requireTenant(tenantId);
        if (job == null) throw new IllegalArgumentException("job must not be null");
        job.setTenantId(tenantId.value());
        KnowledgeIngestionJobDO data = MapstructUtils.convert(job, KnowledgeIngestionJobDO.class);
        requireAffected(jobMapper.insert(data), "insert knowledge ingestion job");
        job.setId(data.getId());
        return job;
    }

    public void updateJob(TenantId tenantId, KnowledgeIngestionJobBO job) {
        requireTenant(tenantId);
        if (job == null || job.getId() == null) {
            throw new IllegalArgumentException("job and id are required");
        }
        job.setTenantId(tenantId.value());
        requireAffected(
                jobMapper.updateByQuery(
                        MapstructUtils.convert(job, KnowledgeIngestionJobDO.class),
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getId, job.getId())),
                "update knowledge ingestion job");
    }

    public KnowledgeIngestionJobBO claimIngestionJob(TenantId tenantId, Long jobId) {
        requireTenant(tenantId);
        KnowledgeIngestionJobBO job = findJob(tenantId, jobId);
        if (job == null || !"INGEST".equals(job.getJobType())
                || job.getJobStatus() != IngestionJobStatus.PENDING) return null;
        long currentVersion = job.getLockVersion() == null ? 0L : job.getLockVersion();
        LocalDateTime now = LocalDateTime.now();
        KnowledgeIngestionJobDO update = new KnowledgeIngestionJobDO();
        update.setJobStatus(IngestionJobStatus.RUNNING.code());
        update.setStage(IngestionJobStage.STARTING.code());
        update.setProgress(1);
        update.setAttempts((job.getAttempts() == null ? 0 : job.getAttempts()) + 1);
        update.setErrorMessage(null);
        update.setStartedTime(now);
        update.setHeartbeatTime(now);
        update.setFinishedTime(null);
        update.setLockVersion(currentVersion + 1);
        int affected =
                jobMapper.updateByQuery(
                        update,
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getId, jobId)
                                .eq(KnowledgeIngestionJobDO::getJobType, "INGEST")
                                .eq(KnowledgeIngestionJobDO::getJobStatus, IngestionJobStatus.PENDING.code())
                                .eq(KnowledgeIngestionJobDO::getLockVersion, currentVersion)
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0));
        if (affected != 1) return null;
        job.setJobStatus(IngestionJobStatus.RUNNING);
        job.setStage(IngestionJobStage.STARTING);
        job.setProgress(1);
        job.setAttempts(update.getAttempts());
        job.setErrorMessage(null);
        job.setStartedTime(now);
        job.setHeartbeatTime(now);
        job.setFinishedTime(null);
        job.setLockVersion(currentVersion + 1);
        return job;
    }

    public boolean recoverStaleIngestionJob(
            TenantId tenantId, KnowledgeIngestionJobBO job, LocalDateTime heartbeatBefore) {
        requireTenant(tenantId);
        if (job == null || job.getId() == null || job.getLockVersion() == null) return false;
        boolean retry = job.getAttempts() < job.getMaxAttempts();
        LocalDateTime now = LocalDateTime.now();
        KnowledgeIngestionJobDO update = new KnowledgeIngestionJobDO();
        update.setJobStatus(
                (retry ? IngestionJobStatus.PENDING : IngestionJobStatus.FAILED).code());
        update.setStage(
                (retry ? IngestionJobStage.RECOVERED : IngestionJobStage.FAILED).code());
        update.setErrorMessage("任务租约超时，等待恢复");
        update.setHeartbeatTime(now);
        update.setFinishedTime(retry ? null : now);
        update.setLockVersion(job.getLockVersion() + 1);
        int changed =
                jobMapper.updateByQuery(
                        update,
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getId, job.getId())
                                .eq(KnowledgeIngestionJobDO::getJobType, "INGEST")
                                .eq(KnowledgeIngestionJobDO::getJobStatus, IngestionJobStatus.RUNNING.code())
                                .eq(KnowledgeIngestionJobDO::getLockVersion, job.getLockVersion())
                                .lt(KnowledgeIngestionJobDO::getHeartbeatTime, heartbeatBefore)
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0));
        if (changed != 1 || retry || job.getDocumentId() == null || job.getVersionId() == null) {
            return changed == 1;
        }
        KnowledgeDocumentDO documentUpdate = new KnowledgeDocumentDO();
        documentUpdate.setParseStatus(DocumentParseStatus.FAILED.code());
        documentMapper.updateByQuery(
                documentUpdate,
                QueryWrapper.create()
                        .eq(KnowledgeDocumentDO::getTenantId, tenantId.value())
                        .eq(KnowledgeDocumentDO::getId, job.getDocumentId())
                        .eq(KnowledgeDocumentDO::getCurrentVersionId, job.getVersionId()));
        KnowledgeDocumentVersionDO versionUpdate = new KnowledgeDocumentVersionDO();
        versionUpdate.setParseStatus(DocumentParseStatus.FAILED.code());
        versionMapper.updateByQuery(
                versionUpdate,
                QueryWrapper.create()
                        .eq(KnowledgeDocumentVersionDO::getTenantId, tenantId.value())
                        .eq(KnowledgeDocumentVersionDO::getId, job.getVersionId())
                        .eq(KnowledgeDocumentVersionDO::getDocumentId, job.getDocumentId()));
        return true;
    }

    public boolean heartbeatIngestionJob(
            TenantId tenantId, Long jobId, Long lockVersion, LocalDateTime heartbeatTime) {
        requireTenant(tenantId);
        KnowledgeIngestionJobBO job = findJob(tenantId, jobId);
        if (job == null || job.getLockVersion() == null
                || !job.getLockVersion().equals(lockVersion)) return false;
        if (jobMapper.lockClaimedIngestionJob(
                        tenantId.value(), jobId, job.getDocumentId(), job.getVersionId(), lockVersion)
                == null) return false;
        KnowledgeIngestionJobDO update = new KnowledgeIngestionJobDO();
        update.setHeartbeatTime(heartbeatTime);
        return jobMapper.updateByQuery(
                        update,
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getId, jobId)
                                .eq(KnowledgeIngestionJobDO::getJobType, "INGEST")
                                .eq(KnowledgeIngestionJobDO::getJobStatus, IngestionJobStatus.RUNNING.code())
                                .eq(KnowledgeIngestionJobDO::getLockVersion, lockVersion)
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0))
                == 1;
    }

    public boolean updateClaimedIngestionJob(TenantId tenantId, KnowledgeIngestionJobBO job) {
        requireTenant(tenantId);
        if (job == null || job.getId() == null || job.getLockVersion() == null) return false;
        if (jobMapper.lockClaimedIngestionJob(
                        tenantId.value(),
                        job.getId(),
                        job.getDocumentId(),
                        job.getVersionId(),
                        job.getLockVersion())
                == null) return false;
        job.setTenantId(tenantId.value());
        return jobMapper.updateByQuery(
                        MapstructUtils.convert(job, KnowledgeIngestionJobDO.class),
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getId, job.getId())
                                .eq(KnowledgeIngestionJobDO::getJobType, "INGEST")
                                .eq(KnowledgeIngestionJobDO::getJobStatus, IngestionJobStatus.RUNNING.code())
                                .eq(KnowledgeIngestionJobDO::getLockVersion, job.getLockVersion())
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0))
                == 1;
    }

    public boolean failClaimedIngestion(
            TenantId tenantId, KnowledgeIngestionJobBO job, DocumentParseStatus documentParseStatus) {
        requireTenant(tenantId);
        if (job == null || job.getId() == null || job.getLockVersion() == null) return false;
        if (jobMapper.lockClaimedIngestionJob(
                        tenantId.value(),
                        job.getId(),
                        job.getDocumentId(),
                        job.getVersionId(),
                        job.getLockVersion())
                == null) return false;
        KnowledgeIngestionJobDO update = MapstructUtils.convert(job, KnowledgeIngestionJobDO.class);
        int changed =
                jobMapper.updateByQuery(
                        update,
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getId, job.getId())
                                .eq(KnowledgeIngestionJobDO::getJobType, "INGEST")
                                .eq(KnowledgeIngestionJobDO::getJobStatus, IngestionJobStatus.RUNNING.code())
                                .eq(KnowledgeIngestionJobDO::getLockVersion, job.getLockVersion())
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0));
        if (changed != 1) return false;
        com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDocumentDO documentUpdate =
                new com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDocumentDO();
        documentUpdate.setParseStatus(
                documentParseStatus == null ? null : documentParseStatus.code());
        documentMapper.updateByQuery(
                documentUpdate,
                QueryWrapper.create()
                        .eq(KnowledgeDocumentDO::getTenantId, tenantId.value())
                        .eq(KnowledgeDocumentDO::getId, job.getDocumentId())
                        .eq(KnowledgeDocumentDO::getCurrentVersionId, job.getVersionId()));
        return true;
    }

    public boolean cancelIngestionJob(TenantId tenantId, KnowledgeIngestionJobBO job) {
        requireTenant(tenantId);
        if (job == null || job.getId() == null) return false;
        KnowledgeIngestionJobDO update = new KnowledgeIngestionJobDO();
        update.setJobStatus(IngestionJobStatus.CANCELLED.code());
        update.setStage(
                (job.getStage() == IngestionJobStage.SUPERSEDED
                                ? IngestionJobStage.SUPERSEDED
                                : IngestionJobStage.CANCELLED)
                        .code());
        update.setFinishedTime(LocalDateTime.now());
        update.setLockVersion((job.getLockVersion() == null ? 0L : job.getLockVersion()) + 1);
        return jobMapper.updateByQuery(
                        update,
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getId, job.getId())
                                .eq(KnowledgeIngestionJobDO::getJobType, "INGEST")
                                .eq(KnowledgeIngestionJobDO::getLockVersion,
                                        job.getLockVersion() == null ? 0L : job.getLockVersion())
                                .in(
                                KnowledgeIngestionJobDO::getJobStatus,
                                IngestionJobStatus.PENDING.code(),
                                IngestionJobStatus.RUNNING.code())
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0))
                == 1;
    }

    public boolean completeClaimedIngestion(
            TenantId tenantId,
            KnowledgeIngestionJobBO job,
            KnowledgeDocumentVersionBO version,
            com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO document,
            String parsedTitle) {
        requireTenant(tenantId);
        if (job == null || job.getId() == null || job.getLockVersion() == null
                || version == null || document == null) return false;
        if (jobMapper.lockClaimedIngestionJob(
                        tenantId.value(),
                        job.getId(),
                        job.getDocumentId(),
                        job.getVersionId(),
                        job.getLockVersion())
                == null) return false;
        com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDocumentDO docUpdate =
                new com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeDocumentDO();
        docUpdate.setContent(document.getContent());
        docUpdate.setParseStatus(
                document.getParseStatus() == null ? null : document.getParseStatus().code());
        requireAffected(
                documentMapper.updateByQuery(
                        docUpdate,
                        QueryWrapper.create()
                                .eq(KnowledgeDocumentDO::getTenantId, tenantId.value())
                                .eq(KnowledgeDocumentDO::getId, document.getId())
                                .eq(KnowledgeDocumentDO::getCurrentVersionId, version.getId())),
                "publish ingested document content");
        if (parsedTitle != null && !parsedTitle.isBlank()
                && (version.getTitle() == null || version.getTitle().isBlank())) {
            version.setTitle(parsedTitle);
        }
        requireAffected(
                versionMapper.updateByQuery(
                        MapstructUtils.convert(version, KnowledgeDocumentVersionDO.class),
                        QueryWrapper.create()
                                .eq(KnowledgeDocumentVersionDO::getTenantId, tenantId.value())
                                .eq(KnowledgeDocumentVersionDO::getId, version.getId())
                                .eq(KnowledgeDocumentVersionDO::getDocumentId, job.getDocumentId())),
                "publish ingested document version");
        KnowledgeIngestionJobDO completed = new KnowledgeIngestionJobDO();
        completed.setJobStatus(IngestionJobStatus.SUCCEEDED.code());
        completed.setStage(IngestionJobStage.COMPLETED.code());
        completed.setProgress(100);
        completed.setHeartbeatTime(LocalDateTime.now());
        completed.setFinishedTime(LocalDateTime.now());
        requireAffected(
                jobMapper.updateByQuery(
                        completed,
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getId, job.getId())
                                .eq(KnowledgeIngestionJobDO::getJobType, "INGEST")
                                .eq(KnowledgeIngestionJobDO::getJobStatus, IngestionJobStatus.RUNNING.code())
                                .eq(KnowledgeIngestionJobDO::getLockVersion, job.getLockVersion())
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0)),
                "complete claimed ingestion job");
        job.setJobStatus(IngestionJobStatus.SUCCEEDED);
        job.setStage(IngestionJobStage.COMPLETED);
        job.setProgress(100);
        job.setHeartbeatTime(completed.getHeartbeatTime());
        job.setFinishedTime(completed.getFinishedTime());
        return true;
    }

    public PageData<KnowledgeIngestionJobBO> pageJobsByTenant(
            TenantId tenantId, int pageNum, int pageSize, Long spaceId, IngestionJobStatus status) {
        return pageJobsByVisibleSpaces(
                tenantId, pageNum, pageSize, spaceId == null ? null : List.of(spaceId), status);
    }

    /**
     * 分页查询租户下未删除摄取任务，可按空间标识集合与状态过滤（集合为 null 不限定、
     * 为空直接返回空页），按标识降序；总条数为全部过滤条件生效后的计数。
     *
     * @param tenantId 任务所属租户标识
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param spaceIds 限定空间标识集合，为 null 时不限定
     * @param status 任务状态过滤，为 null 时不过滤
     * @return 当前页任务与过滤后总条数
     */
    public PageData<KnowledgeIngestionJobBO> pageJobsByVisibleSpaces(
            TenantId tenantId,
            int pageNum,
            int pageSize,
            Collection<Long> spaceIds,
            IngestionJobStatus status) {
        requireTenant(tenantId);
        if (spaceIds != null && spaceIds.isEmpty()) {
            return new PageData<>(List.of(), 0);
        }
        QueryWrapper query =
                QueryWrapper.create()
                        .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                        .eq(KnowledgeIngestionJobDO::getDelFlag, 0);
        if (spaceIds != null) {
            query.in(KnowledgeIngestionJobDO::getSpaceId, spaceIds);
        }
        if (status != null) {
            query.eq(KnowledgeIngestionJobDO::getJobStatus, status.code());
        }
        Page<KnowledgeIngestionJobDO> page =
                jobMapper.paginate(
                        pageNum, pageSize, query.orderBy(KnowledgeIngestionJobDO::getId, false));
        return new PageData<>(
                MapstructUtils.convert(page.getRecords(), KnowledgeIngestionJobBO.class),
                page.getTotalRow());
    }

    public List<KnowledgeIngestionJobBO> pollPendingJobs(int limit) {
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(
                        () ->
                                jobMapper.selectListByQuery(
                                        QueryWrapper.create()
                                                .eq(
                                                        KnowledgeIngestionJobDO::getJobStatus,
                                                        IngestionJobStatus.PENDING.code())
                                                .eq(KnowledgeIngestionJobDO::getJobType, "INGEST")
                                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0)
                                                .orderBy(
                                                        KnowledgeIngestionJobDO::getCreateTime,
                                                        true)
                                                .limit(0, limit))),
                KnowledgeIngestionJobBO.class);
    }

    public List<KnowledgeIngestionJobBO> findStaleJobs(LocalDateTime heartbeatBefore) {
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(
                        () ->
                                jobMapper.selectListByQuery(
                                        QueryWrapper.create()
                                                .eq(
                                                        KnowledgeIngestionJobDO::getJobStatus,
                                                        IngestionJobStatus.RUNNING.code())
                                                .eq(KnowledgeIngestionJobDO::getJobType, "INGEST")
                                                .lt(
                                                        KnowledgeIngestionJobDO::getHeartbeatTime,
                                                        heartbeatBefore)
                                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0))),
                KnowledgeIngestionJobBO.class);
    }
}
