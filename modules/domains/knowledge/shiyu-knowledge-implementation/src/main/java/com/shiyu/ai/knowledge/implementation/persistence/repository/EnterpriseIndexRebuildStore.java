package com.shiyu.ai.knowledge.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.common.mybatis.tenant.TenantQueryExecutor;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStage;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStatus;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeIngestionJobBO;
import com.shiyu.ai.knowledge.implementation.persistence.dataobject.KnowledgeIngestionJobDO;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeIngestionJobMapper;
import com.shiyu.ai.knowledge.implementation.persistence.mapper.KnowledgeSpaceMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * 索引重建聚合的持久化操作（租约、任务认领与恢复，横跨空间与任务两张表）。
 */
final class EnterpriseIndexRebuildStore extends KnowledgeEnterpriseRepositorySupport {

    private final KnowledgeSpaceMapper spaceMapper;
    private final KnowledgeIngestionJobMapper jobMapper;
    /** 认领重建任务前需先读任务行，复用任务仓储的查询。 */
    private final EnterpriseIngestionJobStore jobStore;

    EnterpriseIndexRebuildStore(
            KnowledgeSpaceMapper spaceMapper,
            KnowledgeIngestionJobMapper jobMapper,
            EnterpriseIngestionJobStore jobStore) {
        this.spaceMapper = spaceMapper;
        this.jobMapper = jobMapper;
        this.jobStore = jobStore;
    }

    public Long claimIndexRebuildLease(TenantId tenantId, Long spaceId) {
        return claimIndexRebuildLeaseInternal(tenantId, spaceId, null);
    }

    public Long claimIndexRebuildLease(TenantId tenantId, Long spaceId, Long jobId) {
        if (jobId == null) return null;
        return claimIndexRebuildLeaseInternal(tenantId, spaceId, jobId);
    }

    private Long claimIndexRebuildLeaseInternal(TenantId tenantId, Long spaceId, Long jobId) {
        requireTenant(tenantId);
        if (spaceId == null) return null;
        if (spaceMapper.lockSpaceForIndexRebuild(tenantId.value(), spaceId) == null) return null;
        Long activeVersion = spaceMapper.activeIndexVersion(tenantId.value(), spaceId);
        if (activeVersion == null) return null;
        String leaseKey = "INDEX_REBUILD_LEASE:" + spaceId;
        LocalDateTime staleBefore = LocalDateTime.now().minusMinutes(5);
        KnowledgeIngestionJobDO lease =
                jobMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getSpaceId, spaceId)
                                .eq(KnowledgeIngestionJobDO::getJobType, "INDEX_REBUILD_LEASE")
                                .eq(KnowledgeIngestionJobDO::getJobKey, leaseKey)
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0));
        LocalDateTime now = LocalDateTime.now();
        if (lease == null) {
            KnowledgeIngestionJobDO created = new KnowledgeIngestionJobDO();
            created.setJobKey(leaseKey);
            created.setJobType("INDEX_REBUILD_LEASE");
            created.setTenantId(tenantId.value());
            created.setSpaceId(spaceId);
            created.setJobStatus(IngestionJobStatus.SUCCEEDED.code());
            created.setStage(IngestionJobStage.IDLE.code());
            created.setProgress(100);
            created.setAttempts(0);
            created.setMaxAttempts(Integer.MAX_VALUE);
            created.setLockVersion(Math.max(0L, activeVersion));
            created.setDelFlag(0);
            if (jobMapper.insert(created) != 1) return null;
            lease = created;
        }
        lease.setTenantId(tenantId.value());
        if (jobId != null) lease.setCheckpointData(jobId.toString());
        long oldVersion = lease.getLockVersion() == null ? 0 : lease.getLockVersion();
        if (IngestionJobStatus.RUNNING.code().equals(lease.getJobStatus())
                && lease.getHeartbeatTime() != null
                && !lease.getHeartbeatTime().isBefore(staleBefore)) return null;
        long newVersion = Math.max(oldVersion, activeVersion) + 1;
        int changed =
                jobMapper.claimIndexRebuildLease(
                        tenantId.value(),
                        lease.getId(),
                        leaseKey,
                        jobId == null ? Objects.toString(lease.getCheckpointData(), "") : jobId.toString(),
                        oldVersion,
                        newVersion,
                        now,
                        staleBefore);
        return changed == 1 ? newVersion : null;
    }

    public boolean heartbeatIndexRebuildLease(
            TenantId tenantId, Long spaceId, Long fencingVersion, LocalDateTime heartbeatTime) {
        requireTenant(tenantId);
        return jobMapper.heartbeatIndexRebuildLease(
                        tenantId.value(),
                        spaceId,
                        "INDEX_REBUILD_LEASE:" + spaceId,
                        fencingVersion,
                        heartbeatTime)
                == 1;
    }

    public boolean activateIndexRebuild(
            TenantId tenantId,
            Long spaceId,
            Long fencingVersion,
            Long expectedActiveVersion,
            Long newActiveVersion) {
        requireTenant(tenantId);
        LocalDateTime now = LocalDateTime.now();
        return spaceMapper.activateIndexRebuild(
                        tenantId.value(),
                        spaceId,
                        "INDEX_REBUILD_LEASE:" + spaceId,
                        fencingVersion,
                        now.minusSeconds(90),
                        expectedActiveVersion,
                        newActiveVersion,
                        null,
                        null)
                == 1;
    }

    public boolean activateIndexRebuild(
            TenantId tenantId,
            Long spaceId,
            Long fencingVersion,
            Long expectedActiveVersion,
            Long newActiveVersion,
            Long jobId,
            Long jobLockVersion) {
        requireTenant(tenantId);
        if (jobMapper.lockCurrentIndexRebuildJob(tenantId.value(), jobId, jobLockVersion) == null) {
            return false;
        }
        if (jobMapper.markIndexRebuildActivating(tenantId.value(), jobId, jobLockVersion) != 1) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        int activated;
        try {
            activated =
                    spaceMapper.activateIndexRebuild(
                            tenantId.value(),
                            spaceId,
                            "INDEX_REBUILD_LEASE:" + spaceId,
                            fencingVersion,
                            now.minusSeconds(90),
                            expectedActiveVersion,
                            newActiveVersion,
                            jobId == null ? null : jobId.toString(),
                            jobLockVersion);
        } catch (RuntimeException activationFailure) {
            jobMapper.resetIndexRebuildActivation(
                    tenantId.value(), jobId, jobLockVersion);
            throw activationFailure;
        }
        if (activated != 1) {
            jobMapper.resetIndexRebuildActivation(
                    tenantId.value(), jobId, jobLockVersion);
            throw new IllegalStateException("Index rebuild lease was lost before activation");
        }
        return true;
    }

    public boolean releaseIndexRebuildLease(
            TenantId tenantId, Long spaceId, Long fencingVersion, boolean succeeded) {
        requireTenant(tenantId);
        return jobMapper.releaseIndexRebuildLease(
                        tenantId.value(),
                        spaceId,
                        "INDEX_REBUILD_LEASE:" + spaceId,
                        fencingVersion,
                        LocalDateTime.now(),
                        succeeded)
                == 1;
    }

    public boolean isIndexRebuildJobCurrent(
            TenantId tenantId, Long jobId, Long lockVersion) {
        requireTenant(tenantId);
        if (jobId == null || lockVersion == null) return false;
        return jobMapper.currentIndexRebuildJob(tenantId.value(), jobId, lockVersion) != null;
    }

    public boolean beginIndexRebuildAttempt(TenantId tenantId, Long jobId, Long lockVersion) {
        requireTenant(tenantId);
        return jobMapper.beginIndexRebuildAttempt(
                        tenantId.value(), jobId, lockVersion, LocalDateTime.now())
                == 1;
    }

    public boolean cancelIndexRebuildJob(TenantId tenantId, KnowledgeIngestionJobBO job) {
        requireTenant(tenantId);
        if (job == null || job.getId() == null) return false;
        long lockVersion = job.getLockVersion() == null ? 0L : job.getLockVersion();
        if (job.getJobStatus() == IngestionJobStatus.RUNNING
                && jobMapper.lockCurrentIndexRebuildJob(
                                tenantId.value(), job.getId(), lockVersion)
                        == null) {
            return false;
        }
        int changed = jobMapper.cancelIndexRebuildJob(
                tenantId.value(), job.getId(), lockVersion, LocalDateTime.now());
        if (changed != 1) return false;
        if (job.getJobStatus() == IngestionJobStatus.RUNNING && job.getSpaceId() != null) {
            jobMapper.fenceRunningIndexRebuildLease(
                    tenantId.value(),
                    job.getSpaceId(),
                    "INDEX_REBUILD_LEASE:" + job.getSpaceId(),
                    job.getId().toString(),
                    LocalDateTime.now());
        }
        return true;
    }

    public List<KnowledgeIngestionJobBO> pollPendingIndexRebuildJobs(int limit) {
        if (limit < 1) return List.of();
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(
                        () ->
                                jobMapper.selectListByQuery(
                                        QueryWrapper.create()
                                                .eq(
                                                        KnowledgeIngestionJobDO::getJobType,
                                                        "INDEX_REBUILD")
                                                .eq(
                                                        KnowledgeIngestionJobDO::getJobStatus,
                                                        IngestionJobStatus.PENDING.code())
                                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0)
                                                .orderBy(
                                                        KnowledgeIngestionJobDO::getCreateTime,
                                                        true)
                                                .limit(0, Math.min(limit, 100)))),
                KnowledgeIngestionJobBO.class);
    }

    public KnowledgeIngestionJobBO claimIndexRebuildJob(TenantId tenantId, Long jobId) {
        requireTenant(tenantId);
        KnowledgeIngestionJobBO job = jobStore.findJob(tenantId, jobId);
        if (job == null || !"INDEX_REBUILD".equals(job.getJobType())
                || job.getJobStatus() != IngestionJobStatus.PENDING) return null;
        long currentVersion = job.getLockVersion() == null ? 0L : job.getLockVersion();
        long nextVersion = currentVersion + 1;
        LocalDateTime now = LocalDateTime.now();
        KnowledgeIngestionJobDO update = new KnowledgeIngestionJobDO();
        update.setJobStatus(IngestionJobStatus.RUNNING.code());
        update.setStage(IngestionJobStage.BUILDING.code());
        update.setProgress(1);
        update.setErrorMessage(null);
        update.setStartedTime(now);
        update.setHeartbeatTime(now);
        update.setFinishedTime(null);
        update.setLockVersion(nextVersion);
        int affected =
                jobMapper.updateByQuery(
                        update,
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getId, jobId)
                                .eq(KnowledgeIngestionJobDO::getJobType, "INDEX_REBUILD")
                                .eq(KnowledgeIngestionJobDO::getJobStatus, IngestionJobStatus.PENDING.code())
                                .eq(KnowledgeIngestionJobDO::getLockVersion, currentVersion)
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0));
        if (affected != 1) return null;
        job.setJobStatus(IngestionJobStatus.RUNNING);
        job.setStage(IngestionJobStage.BUILDING);
        job.setProgress(1);
        job.setErrorMessage(null);
        job.setStartedTime(now);
        job.setHeartbeatTime(now);
        job.setFinishedTime(null);
        job.setLockVersion(nextVersion);
        return job;
    }

    public List<KnowledgeIngestionJobBO> findStaleIndexRebuildJobs(
            LocalDateTime heartbeatBefore) {
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(
                        () ->
                                jobMapper.selectListByQuery(
                                        QueryWrapper.create()
                                                .eq(
                                                        KnowledgeIngestionJobDO::getJobType,
                                                        "INDEX_REBUILD")
                                                .eq(
                                                        KnowledgeIngestionJobDO::getJobStatus,
                                                        IngestionJobStatus.RUNNING.code())
                                                .lt(
                                                        KnowledgeIngestionJobDO::getHeartbeatTime,
                                                        heartbeatBefore)
                                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0))),
                KnowledgeIngestionJobBO.class);
    }

    public boolean recoverStaleIndexRebuildJob(
            TenantId tenantId, KnowledgeIngestionJobBO job, LocalDateTime heartbeatBefore) {
        requireTenant(tenantId);
        if (job == null || job.getId() == null) return false;
        long currentVersion = job.getLockVersion() == null ? 0L : job.getLockVersion();
        int attempts = job.getAttempts() == null ? 0 : job.getAttempts();
        int maxAttempts = job.getMaxAttempts() == null ? 3 : job.getMaxAttempts();
        boolean retry = attempts < maxAttempts;
        LocalDateTime now = LocalDateTime.now();
        KnowledgeIngestionJobDO update = new KnowledgeIngestionJobDO();
        update.setJobStatus(
                (retry ? IngestionJobStatus.PENDING : IngestionJobStatus.FAILED).code());
        update.setStage(
                (retry ? IngestionJobStage.RECOVERED : IngestionJobStage.FAILED).code());
        update.setErrorMessage("索引任务租约超时，等待恢复");
        update.setHeartbeatTime(now);
        update.setFinishedTime(retry ? null : now);
        update.setLockVersion(currentVersion + 1);
        int changed =
                jobMapper.updateByQuery(
                        update,
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getId, job.getId())
                                .eq(KnowledgeIngestionJobDO::getJobType, "INDEX_REBUILD")
                                .eq(KnowledgeIngestionJobDO::getJobStatus, IngestionJobStatus.RUNNING.code())
                                .eq(KnowledgeIngestionJobDO::getLockVersion, currentVersion)
                                .lt(KnowledgeIngestionJobDO::getHeartbeatTime, heartbeatBefore)
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0));
        if (changed != 1) return false;
        if (job.getSpaceId() != null) {
            jobMapper.fenceRunningIndexRebuildLease(
                    tenantId.value(),
                    job.getSpaceId(),
                    "INDEX_REBUILD_LEASE:" + job.getSpaceId(),
                    job.getId().toString(),
                    now);
        }
        return true;
    }

    public boolean heartbeatIndexRebuildJob(
            TenantId tenantId, Long jobId, Long lockVersion, LocalDateTime heartbeatTime) {
        requireTenant(tenantId);
        KnowledgeIngestionJobDO update = new KnowledgeIngestionJobDO();
        update.setHeartbeatTime(heartbeatTime);
        return jobMapper.updateByQuery(
                        update,
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getId, jobId)
                                .eq(KnowledgeIngestionJobDO::getJobType, "INDEX_REBUILD")
                                .eq(KnowledgeIngestionJobDO::getJobStatus, IngestionJobStatus.RUNNING.code())
                                .eq(KnowledgeIngestionJobDO::getLockVersion, lockVersion)
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0))
                == 1;
    }

    public boolean updateIndexRebuildJob(TenantId tenantId, KnowledgeIngestionJobBO job) {
        requireTenant(tenantId);
        if (job == null || job.getId() == null || job.getLockVersion() == null) return false;
        job.setTenantId(tenantId.value());
        return jobMapper.updateByQuery(
                        MapstructUtils.convert(job, KnowledgeIngestionJobDO.class),
                        QueryWrapper.create()
                                .eq(KnowledgeIngestionJobDO::getTenantId, tenantId.value())
                                .eq(KnowledgeIngestionJobDO::getId, job.getId())
                                .eq(KnowledgeIngestionJobDO::getJobType, "INDEX_REBUILD")
                                .eq(KnowledgeIngestionJobDO::getJobStatus, IngestionJobStatus.RUNNING.code())
                                .eq(KnowledgeIngestionJobDO::getLockVersion, job.getLockVersion())
                                .eq(KnowledgeIngestionJobDO::getDelFlag, 0))
                == 1;
    }
}
