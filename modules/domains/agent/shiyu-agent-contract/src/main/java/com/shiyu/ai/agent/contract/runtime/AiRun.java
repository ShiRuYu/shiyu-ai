package com.shiyu.ai.agent.contract.runtime;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import java.time.Instant;
import java.util.Objects;

/**
 * 一次 AI 运行的持久化记录：统一承载 Agent 执行、会话生成等来源的运行投影，
 * 供运行列表、用量统计与事件回放查询；状态经 {@link #transition} 受控流转，
 * 终态不可再变，version 每次流转递增作乐观锁。
 *
 * @param id 运行标识，非空
 * @param tenantId 所属租户，非空，隔离边界
 * @param ownerUserId 发起用户，非空
 * @param appId 关联 AI 应用标识，非应用来源可为 null
 * @param appVersionId 关联应用版本标识，可为 null
 * @param sourceType 运行来源类型（如 Agent 执行、会话生成），必填
 * @param sourceId 来源侧记录标识，必填
 * @param parentRunId 父运行标识，子运行（嵌套调用）才有，可为 null
 * @param traceId 链路追踪标识，可为 null
 * @param conversationId 关联会话标识，可为 null
 * @param generationId 关联生成标识，可为 null
 * @param executionId 关联 Agent 执行标识，可为 null
 * @param model 实际使用的模型名，可为 null
 * @param promptHash 提示词内容哈希，用于审计与去重，可为 null
 * @param status 运行状态，为 null 时归一为 CREATED
 * @param promptTokens 输入 token 数，负数钳制为 0
 * @param completionTokens 输出 token 数，负数钳制为 0
 * @param estimatedUsage token 数是否为估算值（上游未报用量时为 true）
 * @param costSnapshot 成本快照（JSON 文本），可为 null
 * @param createdAt 创建时间，为 null 时取当前时刻
 * @param completedAt 完成时间，未终态可为 null
 * @param errorCode 失败错误码，成功或未结束为 null
 * @param version 乐观锁版本，每次状态流转递增
 * @param lastEventSeq 已写入的最后一个事件序号，负数钳制为 0，无事件为 0
 */
public record AiRun(
        String id,
        TenantId tenantId,
        UserId ownerUserId,
        String appId,
        String appVersionId,
        AiRunSource sourceType,
        String sourceId,
        String parentRunId,
        String traceId,
        String conversationId,
        String generationId,
        String executionId,
        String model,
        String promptHash,
        AiRunStatus status,
        long promptTokens,
        long completionTokens,
        boolean estimatedUsage,
        String costSnapshot,
        Instant createdAt,
        Instant completedAt,
        String errorCode,
        long version,
        long lastEventSeq) {
    public AiRun(
            String id,
            TenantId tenantId,
            UserId ownerUserId,
            String appId,
            String appVersionId,
            AiRunSource sourceType,
            String sourceId,
            String parentRunId,
            String traceId,
            String conversationId,
            String generationId,
            String executionId,
            String model,
            String promptHash,
            AiRunStatus status,
            long promptTokens,
            long completionTokens,
            boolean estimatedUsage,
            String costSnapshot,
            Instant createdAt,
            Instant completedAt,
            String errorCode,
            long version) {
        this(
                id,
                tenantId,
                ownerUserId,
                appId,
                appVersionId,
                sourceType,
                sourceId,
                parentRunId,
                traceId,
                conversationId,
                generationId,
                executionId,
                model,
                promptHash,
                status,
                promptTokens,
                completionTokens,
                estimatedUsage,
                costSnapshot,
                createdAt,
                completedAt,
                errorCode,
                version,
                0);
    }

    public AiRun {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("run id is required");
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        Objects.requireNonNull(ownerUserId, "ownerUserId must not be null");
        if (sourceType == null || sourceId == null || sourceId.isBlank())
            throw new IllegalArgumentException("run source is required");
        status = status == null ? AiRunStatus.CREATED : status;
        promptTokens = Math.max(0, promptTokens);
        completionTokens = Math.max(0, completionTokens);
        createdAt = createdAt == null ? Instant.now() : createdAt;
        lastEventSeq = Math.max(0, lastEventSeq);
    }

    public AiRun transition(AiRunStatus next) {
        if (next == null) throw new IllegalArgumentException("next status is required");
        if (status == AiRunStatus.CREATED
                && next != AiRunStatus.RUNNING
                && next != AiRunStatus.CANCELLED)
            throw new IllegalStateException("created run can only start or cancel");
        if (status == AiRunStatus.RUNNING
                && next != AiRunStatus.COMPLETED
                && next != AiRunStatus.FAILED
                && next != AiRunStatus.CANCELLED)
            throw new IllegalStateException("running run can only finish");
        if (status == AiRunStatus.COMPLETED
                || status == AiRunStatus.FAILED
                || status == AiRunStatus.CANCELLED)
            throw new IllegalStateException("terminal run cannot transition");
        return new AiRun(
                id,
                tenantId,
                ownerUserId,
                appId,
                appVersionId,
                sourceType,
                sourceId,
                parentRunId,
                traceId,
                conversationId,
                generationId,
                executionId,
                model,
                promptHash,
                next,
                promptTokens,
                completionTokens,
                estimatedUsage,
                costSnapshot,
                createdAt,
                next == AiRunStatus.RUNNING ? completedAt : Instant.now(),
                errorCode,
                version + 1,
                lastEventSeq);
    }

    public AiRun withLastEventSeq(long sequence) {
        return new AiRun(
                id,
                tenantId,
                ownerUserId,
                appId,
                appVersionId,
                sourceType,
                sourceId,
                parentRunId,
                traceId,
                conversationId,
                generationId,
                executionId,
                model,
                promptHash,
                status,
                promptTokens,
                completionTokens,
                estimatedUsage,
                costSnapshot,
                createdAt,
                completedAt,
                errorCode,
                version,
                Math.max(0, sequence));
    }
}
