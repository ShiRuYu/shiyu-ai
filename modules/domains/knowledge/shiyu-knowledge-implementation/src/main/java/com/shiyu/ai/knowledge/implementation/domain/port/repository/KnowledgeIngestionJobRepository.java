package com.shiyu.ai.knowledge.implementation.domain.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.knowledge.implementation.domain.DocumentParseStatus;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStatus;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeDocumentVersionBO;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeIngestionJobBO;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 知识摄取任务的持久化端口，含租约领取、心跳与完成/失败提交。
 */
public interface KnowledgeIngestionJobRepository {
    /** 按标识查询摄取任务，不存在时返回 null。 */
    KnowledgeIngestionJobBO findJob(TenantId tenantId, Long id);

    /** 按任务幂等键查询摄取任务，不存在时返回 null。 */
    KnowledgeIngestionJobBO findJobByKey(TenantId tenantId, String jobKey);

    /** 插入摄取任务并返回带生成标识的任务。 */
    KnowledgeIngestionJobBO insertJob(TenantId tenantId, KnowledgeIngestionJobBO job);

    /** 更新摄取任务。 */
    void updateJob(TenantId tenantId, KnowledgeIngestionJobBO job);

    /** 分页查询租户下的摄取任务，可按空间与状态过滤。 */
    PageData<KnowledgeIngestionJobBO> pageJobsByTenant(
            TenantId tenantId, int pageNum, int pageSize, Long spaceId, IngestionJobStatus status);

    /**
     * 分页查询租户下限定空间集合内的摄取任务，可按状态过滤；总条数为集合过滤后的计数。
     * spaceIds 为 null 时不限定，空集合时返回空页。
     */
    PageData<KnowledgeIngestionJobBO> pageJobsByVisibleSpaces(
            TenantId tenantId,
            int pageNum,
            int pageSize,
            Collection<Long> spaceIds,
            IngestionJobStatus status);

    /** 跨租户轮询待处理的摄取任务，供 Worker 领取。 */
    List<KnowledgeIngestionJobBO> pollPendingJobs(int limit);

    /** 原子领取摄取任务并递增租约版本。 */
    KnowledgeIngestionJobBO claimIngestionJob(TenantId tenantId, Long jobId);

    /** 只有租约版本和心跳都未变化时，才恢复超时摄取任务。 */
    boolean recoverStaleIngestionJob(
            TenantId tenantId, KnowledgeIngestionJobBO job, LocalDateTime heartbeatBefore);

    /** 仅当前运行租约可更新摄取任务状态。 */
    boolean updateClaimedIngestionJob(TenantId tenantId, KnowledgeIngestionJobBO job);

    /** 仅当前租约持有者刷新摄取任务心跳。 */
    boolean heartbeatIngestionJob(
            TenantId tenantId, Long jobId, Long lockVersion, LocalDateTime heartbeatTime);

    /** 在一个事务中提交当前租约对应的版本、文档和完成状态。 */
    boolean completeClaimedIngestion(
            TenantId tenantId,
            KnowledgeIngestionJobBO job,
            KnowledgeDocumentVersionBO version,
            KnowledgeDocumentBO document,
            String parsedTitle);

    /** 仅针对仍有效的任务版本更新失败或重试状态。 */
    boolean failClaimedIngestion(
            TenantId tenantId, KnowledgeIngestionJobBO job, DocumentParseStatus documentParseStatus);

    /** 取消摄取任务并递增租约版本，使旧 Worker 立即失去写权限。 */
    boolean cancelIngestionJob(TenantId tenantId, KnowledgeIngestionJobBO job);

    /** 查询心跳超时的摄取任务，供恢复处理。 */
    List<KnowledgeIngestionJobBO> findStaleJobs(LocalDateTime heartbeatBefore);
}
