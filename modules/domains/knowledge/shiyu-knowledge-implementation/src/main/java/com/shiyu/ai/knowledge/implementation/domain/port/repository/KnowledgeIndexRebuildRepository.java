package com.shiyu.ai.knowledge.implementation.domain.port.repository;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeIngestionJobBO;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 知识索引重建的持久化端口，含空间重建租约与重建任务租约。
 */
public interface KnowledgeIndexRebuildRepository {
    /** 领取跨实例的持久化索引重建租约，并返回隔离版本。 */
    Long claimIndexRebuildLease(TenantId tenantId, Long spaceId);

    /** 代表持久化索引重建任务领取租约。 */
    default Long claimIndexRebuildLease(TenantId tenantId, Long spaceId, Long jobId) {
        return claimIndexRebuildLease(tenantId, spaceId);
    }

    /** 仅在隔离版本仍有效时刷新租约。 */
    boolean heartbeatIndexRebuildLease(
            TenantId tenantId, Long spaceId, Long fencingVersion, LocalDateTime heartbeatTime);

    /** 通过隔离版本保护索引激活，阻止持有过期或被替换租约的线程发布索引。 */
    boolean activateIndexRebuild(
            TenantId tenantId,
            Long spaceId,
            Long fencingVersion,
            Long expectedActiveVersion,
            Long newActiveVersion);

    /** 激活工作线程重建的索引，并与对应持久化任务的取消操作串行协调。 */
    boolean activateIndexRebuild(
            TenantId tenantId,
            Long spaceId,
            Long fencingVersion,
            Long expectedActiveVersion,
            Long newActiveVersion,
            Long jobId,
            Long jobLockVersion);

    /** 仅在隔离版本仍有效时结束租约。 */
    boolean releaseIndexRebuildLease(
            TenantId tenantId, Long spaceId, Long fencingVersion, boolean succeeded);

    /** 查询待处理的索引重建任务，供独立索引 Worker 领取。 */
    List<KnowledgeIngestionJobBO> pollPendingIndexRebuildJobs(int limit);

    /** 原子领取索引重建任务并递增租约版本。 */
    KnowledgeIngestionJobBO claimIndexRebuildJob(TenantId tenantId, Long jobId);

    /** 查询租约超时的索引重建任务。 */
    List<KnowledgeIngestionJobBO> findStaleIndexRebuildJobs(LocalDateTime heartbeatBefore);

    /** 仅当任务仍由预期租约持有时，恢复超时任务。 */
    boolean recoverStaleIndexRebuildJob(
            TenantId tenantId, KnowledgeIngestionJobBO job, LocalDateTime heartbeatBefore);

    /** 仅为当前租约持有者刷新索引重建任务心跳。 */
    boolean heartbeatIndexRebuildJob(
            TenantId tenantId, Long jobId, Long lockVersion, LocalDateTime heartbeatTime);

    /** 仅允许当前租约持有者写回索引重建任务结果。 */
    boolean updateIndexRebuildJob(TenantId tenantId, KnowledgeIngestionJobBO job);

    /** 取消待执行的重建任务，或使运行中的重建任务及其租约失效。 */
    boolean cancelIndexRebuildJob(TenantId tenantId, KnowledgeIngestionJobBO job);

    /** 检查重建任务是否仍持有预期的运行版本。 */
    boolean isIndexRebuildJobCurrent(TenantId tenantId, Long jobId, Long lockVersion);

    /** 仅在任务领取凭据仍有效时原子累计工作线程的执行次数。 */
    boolean beginIndexRebuildAttempt(TenantId tenantId, Long jobId, Long lockVersion);
}
