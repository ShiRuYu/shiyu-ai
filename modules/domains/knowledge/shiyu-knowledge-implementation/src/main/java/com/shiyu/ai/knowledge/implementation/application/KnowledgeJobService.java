package com.shiyu.ai.knowledge.implementation.application;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.kernel.context.ActorContext;

import java.time.LocalDateTime;

/**
 * 摄取与索引重建任务契约：分页/单查任务状态，并对失败、取消等任务做取消与重试的生命周期控制。
 */
public interface KnowledgeJobService {

    /**
     * 分页列出当前租户的任务，可按空间与状态过滤；指定空间时要求 VIEWER 权限，未指定时逐条过滤掉操作
     * 者无权查看的空间的任务（总条数仍为过滤前计数）。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param spaceId 知识空间标识过滤条件，为空时查全租户
     * @param status 任务状态编码（如 PENDING/FAILED/CANCELLED），为空或未知时不过滤
     * @return 当前页任务视图与总条数
     */
    PageData<JobView> page(
            ActorContext actor, int pageNum, int pageSize, Long spaceId, String status);

    /**
     * 读取单个任务详情，要求对任务所属空间有 VIEWER 权限；任务不存在时抛业务异常。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param id 任务标识
     * @return 任务视图，含类型、阶段、进度、尝试次数与错误信息
     */
    JobView get(ActorContext actor, Long id);

    /**
     * 取消任务：EDITOR 权限下已成功或已取消的任务拒绝取消，其余置为取消；状态被并发改动时抛错提示刷
     * 新。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param id 任务标识
     */
    void cancel(ActorContext actor, Long id);

    /**
     * 重试任务：EDITOR 权限下仅失败（FAILED）或已取消（CANCELLED）的任务可重试，重置为待处理（
     * PENDING/QUEUED）、进度清零、清除错误与完成时间并递增锁版本，等待调度重新领取。
     *
     * @param actor 操作者上下文，含租户与用户身份，用于空间权限校验
     * @param id 任务标识
     */
    void retry(ActorContext actor, Long id);

    /**
     * 任务视图：任务标识/键/类型、空间与文档/版本标识、状态与阶段、进度、尝试次数、错误信息及心跳与
     * 起止时间。
     */
    record JobView(
            Long id,
            String jobKey,
            String jobType,
            Long spaceId,
            Long documentId,
            Long versionId,
            String status,
            String stage,
            Integer progress,
            Integer attempts,
            Integer maxAttempts,
            String errorMessage,
            LocalDateTime heartbeatTime,
            LocalDateTime startedTime,
            LocalDateTime finishedTime,
            LocalDateTime createTime) {}
}
