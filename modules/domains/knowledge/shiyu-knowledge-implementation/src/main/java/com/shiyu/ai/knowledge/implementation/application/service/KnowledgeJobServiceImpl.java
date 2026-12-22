package com.shiyu.ai.knowledge.implementation.application.service;

import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeJobService.JobView;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService.SpaceRole;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeJobService;
import com.shiyu.ai.knowledge.implementation.application.KnowledgeSpaceService;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStage;
import com.shiyu.ai.knowledge.implementation.domain.IngestionJobStatus;
import com.shiyu.ai.knowledge.implementation.domain.model.KnowledgeIngestionJobBO;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeIndexRebuildRepository;
import com.shiyu.ai.knowledge.implementation.domain.port.repository.KnowledgeIngestionJobRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 任务管理实现：查询摄取与索引重建任务并控制其取消/重试；按任务所属空间做 VIEWER/EDITOR 权限校验，取
 * 消按任务类型分发到索引重建或摄取仓储做状态条件更新。
 */
@Service
@RequiredArgsConstructor
public class KnowledgeJobServiceImpl implements KnowledgeJobService {

    /**
     * 摄取任务仓储，分页、查找、取消与重试落库。
     */
    private final KnowledgeIngestionJobRepository jobRepository;
    private final KnowledgeIndexRebuildRepository indexRebuildRepository;
    /**
     * 空间服务，按任务所属空间做权限校验。
     */
    private final KnowledgeSpaceService spaceService;

    /**
     * 按租户分页查任务，可按空间与状态过滤；指定空间时先校验 VIEWER，未指定时按可见空间
     * 标识集合在数据库层过滤（平台管理员不限定），总条数为过滤后计数。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param spaceId 知识空间标识过滤条件，为空时查全租户
     * @param status 任务状态编码，解析为枚举过滤，未知时不过滤
     * @return 当前页任务视图与总条数
     */
    @Override
    public PageData<JobView> page(
            ActorContext actor, int pageNum, int pageSize, Long spaceId, String status) {
        requireActor(actor);
        if (spaceId != null) {
            spaceService.requireAccess(spaceId, KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        }
        PageData<KnowledgeIngestionJobBO> page =
                spaceId != null
                        ? jobRepository.pageJobsByTenant(
                                actor.tenantId(),
                                PageQuery.normalizePageNum(pageNum),
                                PageQuery.normalizePageSize(pageSize),
                                spaceId,
                                IngestionJobStatus.fromCode(status))
                        : jobRepository.pageJobsByVisibleSpaces(
                                actor.tenantId(),
                                PageQuery.normalizePageNum(pageNum),
                                PageQuery.normalizePageSize(pageSize),
                                spaceService.visibleSpaceIds(actor),
                                IngestionJobStatus.fromCode(status));
        return new PageData<>(
                page.getItems().stream().map(this::toView).toList(), page.getTotal());
    }

    /**
     * 按租户定位任务并校验其空间 VIEWER 权限后返回视图；任务不存在时抛业务异常。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param id 任务标识
     * @return 任务视图
     */
    @Override
    public JobView get(ActorContext actor, Long id) {
        KnowledgeIngestionJobBO job = requireJob(actor, id);
        spaceService.requireAccess(job.getSpaceId(), KnowledgeSpaceService.SpaceRole.VIEWER, actor);
        return toView(job);
    }

    /**
     * 事务内取消任务：校验 EDITOR 权限，已成功或已取消的任务拒绝取消；其余按类型做条件更新置取消，状
     * 态已被并发改动时抛错提示刷新。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param id 任务标识
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void cancel(ActorContext actor, Long id) {
        KnowledgeIngestionJobBO job = requireJob(actor, id);
        spaceService.requireAccess(job.getSpaceId(), KnowledgeSpaceService.SpaceRole.EDITOR, actor);
        if (job.getJobStatus() == IngestionJobStatus.SUCCEEDED
                || job.getJobStatus() == IngestionJobStatus.CANCELLED) {
            throw new ServiceException("当前任务不能取消");
        }
        boolean cancelled =
                "INDEX_REBUILD".equals(job.getJobType())
                        ? indexRebuildRepository.cancelIndexRebuildJob(actor.tenantId(), job)
                        : jobRepository.cancelIngestionJob(actor.tenantId(), job);
        if (!cancelled) {
            throw new ServiceException("任务状态已变化，请刷新后重试");
        }
    }

    /**
     * 事务内重试任务：校验 EDITOR 权限，仅 FAILED/CANCELLED 可重试；重置为 PENDING/QUEUED、进度清零
     * 、清错误与完成时间、锁版本加一，等待调度重新领取。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param id 任务标识
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void retry(ActorContext actor, Long id) {
        KnowledgeIngestionJobBO job = requireJob(actor, id);
        spaceService.requireAccess(job.getSpaceId(), KnowledgeSpaceService.SpaceRole.EDITOR, actor);
        if (job.getJobStatus() != IngestionJobStatus.FAILED
                && job.getJobStatus() != IngestionJobStatus.CANCELLED) {
            throw new ServiceException("只有失败或已取消的任务可以重试");
        }
        job.setJobStatus(IngestionJobStatus.PENDING);
        job.setStage(IngestionJobStage.QUEUED);
        job.setProgress(0);
        job.setErrorMessage(null);
        job.setFinishedTime(null);
        job.setLockVersion((job.getLockVersion() == null ? 0L : job.getLockVersion()) + 1);
        jobRepository.updateJob(actor.tenantId(), job);
    }

    private KnowledgeIngestionJobBO requireJob(ActorContext actor, Long id) {
        requireActor(actor);
        KnowledgeIngestionJobBO job = jobRepository.findJob(actor.tenantId(), id);
        if (job == null) throw new ServiceException("任务不存在: " + id);
        return job;
    }

    private void requireActor(ActorContext actor) {
        if (actor == null) throw new ServiceException("actor context is required");
    }

    private JobView toView(KnowledgeIngestionJobBO job) {
        return new JobView(
                job.getId(),
                job.getJobKey(),
                job.getJobType(),
                job.getSpaceId(),
                job.getDocumentId(),
                job.getVersionId(),
                job.getJobStatus() == null ? null : job.getJobStatus().code(),
                job.getStage() == null ? null : job.getStage().code(),
                job.getProgress(),
                job.getAttempts(),
                job.getMaxAttempts(),
                job.getErrorMessage(),
                job.getHeartbeatTime(),
                job.getStartedTime(),
                job.getFinishedTime(),
                job.getCreateTime());
    }
}
