package com.shiyu.ai.agent.implementation.runtime.service;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.agent.implementation.runtime.adapter.inmemory.InMemoryAiRunRepository;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 管理 AI Run 的创建、终态、事件、查询和用量记录；应用版本准入由 AiAppService 校验。
 */
@Slf4j
@Service
public class AiRuntimeService implements AiRuntimePort {
    private final AiRunRepository runs;
    private final AiAppService apps;

    /** 使用内存 Run 与应用仓储创建服务。 */
    public AiRuntimeService() {
        this(new InMemoryAiRunRepository(), new AiAppService());
    }

    /**
     * 使用 Run 仓储和应用服务创建运行时服务。
     *
     * @param runs Run 及事件仓储。
     * @param apps 应用版本准入校验服务。
     */
    @Autowired
    public AiRuntimeService(AiRunRepository runs, AiAppService apps) {
        this.runs = runs;
        this.apps = apps;
    }

    /**
     * 创建 Run 并推进到 RUNNING：先校验应用版本准入，落库后追加 RUN_STARTED 事件；
     * 事件写入失败则尝试把 Run 置 FAILED 并抛原异常。
     *
     * @param context 租户、所有者及应用/会话/generation/execution/trace 关联；
     *                appId 与 appVersionId 必须同时提供或同时为空，traceId 为空时自动生成
     * @param source 触发来源类型
     * @param sourceId 来源对象标识
     * @param model 本次使用的模型名
     * @param prompt 原始提示词，仅 SHA-256 哈希落库
     * @return 已进入 RUNNING 的 Run
     */
    public AiRun startRun(
            AiRunContext context,
            AiRunSource source,
            String sourceId,
            String model,
            String prompt) {
        if (context.appId() != null || context.appVersionId() != null) {
            if (context.appId() == null || context.appVersionId() == null) {
                throw new IllegalArgumentException("app and app version must be provided together");
            }
            apps.requireRunnableVersion(
                    context.appId(),
                    context.appVersionId(),
                    context.tenantId(),
                    context.ownerUserId());
        }
        AiRun run =
                new AiRun(
                        UUID.randomUUID().toString(),
                        context.tenantId(),
                        new UserId(context.ownerUserId()),
                        context.appId(),
                        context.appVersionId(),
                        source,
                        sourceId,
                        null,
                        context.traceId() == null || context.traceId().isBlank()
                                ? UUID.randomUUID().toString()
                                : context.traceId(),
                        context.conversationId(),
                        context.generationId(),
                        context.executionId(),
                        model,
                        hash(prompt),
                        AiRunStatus.CREATED,
                        0,
                        0,
                        true,
                        null,
                        Instant.now(),
                        null,
                        null,
                        0);
        runs.insert(run);
        AiRun running = run.transition(AiRunStatus.RUNNING);
        if (runs.update(running, run.version()) != 1)
            throw new IllegalStateException("run admission conflict");
        try {
            append(
                    running,
                    AiRunEventType.RUN_STARTED,
                    JSONUtils.toJsonString(Map.of("schemaVersion", 1, "source", source.name())),
                    true);
        } catch (RuntimeException eventFailure) {
            try {
                finish(
                        running.id(),
                        running.tenantId(),
                        running.ownerUserId().value(),
                        AiRunStatus.FAILED,
                        "RUN_EVENT_WRITE_FAILED");
            } catch (RuntimeException finishFailure) {
                // 终态写入再失败不能掩盖事件写入的主异常：挂 suppressed 并留痕，Run 可能停在 RUNNING 需人工核查。
                eventFailure.addSuppressed(finishFailure);
                log.warn(
                        "RUN_STARTED 事件写入失败后终态写入亦失败: runId={}, tenantId={}",
                        running.id(),
                        running.tenantId(),
                        finishFailure);
            }
            throw eventFailure;
        }
        return running;
    }

    /**
     * 把 Run 推进到终态（不更新用量与成本，委托仓储完成状态迁移）。
     *
     * @param id Run 标识
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者校验条件
     * @param terminal 目标终态，仅允许 COMPLETED/FAILED/CANCELLED，否则抛 IllegalArgumentException
     * @param errorCode 失败或取消的错误码，可为空
     * @return 终态 Run
     */
    public AiRun finish(
            String id,
            TenantId tenantId,
            long ownerUserId,
            AiRunStatus terminal,
            String errorCode) {
        if (terminal != AiRunStatus.COMPLETED
                && terminal != AiRunStatus.FAILED
                && terminal != AiRunStatus.CANCELLED) {
            throw new IllegalArgumentException("run finish status must be terminal");
        }
        return runs.finishGenerationRun(
                id,
                tenant(tenantId),
                ownerUserId,
                terminal,
                errorCode,
                List.of(),
                null,
                null);
    }

    /**
     * 同五参终态推进，另把可公开错误文案写入终态事件载荷，供 Trace 直接展示失败原因。
     *
     * @param errorDetail 可公开错误文案，可为空
     * @return 终态 Run
     */
    public AiRun finish(
            String id,
            TenantId tenantId,
            long ownerUserId,
            AiRunStatus terminal,
            String errorCode,
            String errorDetail) {
        if (terminal != AiRunStatus.COMPLETED
                && terminal != AiRunStatus.FAILED
                && terminal != AiRunStatus.CANCELLED) {
            throw new IllegalArgumentException("run finish status must be terminal");
        }
        return runs.finishGenerationRun(
                id, tenant(tenantId), ownerUserId, terminal, errorCode, List.of(), null, null,
                errorDetail);
    }

    /**
     * 按事件序号增量拉取 Run 事件，供断线续读。
     *
     * @param id Run 标识
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者校验条件
     * @param afterSeq 增量游标，只返回序号大于该值的事件
     * @param limit 最大返回条数，钳制到 1..1000
     * @return 事件列表
     */
    public List<AiRunEvent> events(
            String id, TenantId tenantId, long ownerUserId, long afterSeq, int limit) {
        return runs.events(
                id, tenant(tenantId), ownerUserId, afterSeq, Math.max(1, Math.min(limit, 1000)));
    }

    /**
     * 列出该租户下所有者的 Run。
     *
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者用户标识
     * @param limit 最大返回条数，由仓储截断
     * @return Run 列表
     */
    public List<AiRun> listRuns(TenantId tenantId, long ownerUserId, int limit) {
        return runs.list(tenant(tenantId), ownerUserId, limit);
    }

    /**
     * 按租户与所有者校验查询 Run，不存在时抛 IllegalArgumentException。
     *
     * @param id Run 标识
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者校验条件
     * @return 匹配的 Run
     */
    public AiRun requireRun(String id, TenantId tenantId, long ownerUserId) {
        return runs.find(id, tenant(tenantId), ownerUserId)
                .orElseThrow(() -> new IllegalArgumentException("run not found"));
    }

    /**
     * 按 generationId 反查关联的 Run，不存在时抛 IllegalArgumentException。
     *
     * @param generationId 生成记录标识
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者校验条件
     * @return 关联的 Run
     */
    public AiRun requireGenerationRun(String generationId, TenantId tenantId, long ownerUserId) {
        return runs.findByGeneration(generationId, tenant(tenantId), ownerUserId)
                .orElseThrow(() -> new IllegalArgumentException("runtime run not found"));
    }

    /**
     * 把 generation 关联到 Run：已关联同一标识时幂等返回，
     * 已关联其他标识或并发更新冲突时抛 IllegalStateException。
     *
     * @param run 目标 Run，不可为空
     * @param generationId 待关联的生成记录标识，不可为空白
     * @return 重新查询的 Run；查不到时回退入参 run
     */
    public AiRun linkGeneration(AiRun run, String generationId) {
        if (run == null || generationId == null || generationId.isBlank())
            throw new IllegalArgumentException("runtime run and generation id are required");
        if (run.generationId() != null && !run.generationId().equals(generationId))
            throw new IllegalStateException("runtime run is already linked to another generation");
        if (run.generationId() == null
                && runs.linkGeneration(
                                run.id(), run.tenantId(), run.ownerUserId().value(), generationId)
                        != 1) {
            throw new IllegalStateException("runtime generation link was modified");
        }
        return runs.find(run.id(), run.tenantId(), run.ownerUserId().value()).orElse(run);
    }

    /**
     * 按 executionId 反查关联的 Run，不存在时抛 IllegalArgumentException。
     *
     * @param executionId Agent 执行标识
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者校验条件
     * @return 关联的 Run
     */
    public AiRun requireExecutionRun(String executionId, TenantId tenantId, long ownerUserId) {
        return runs.findByExecution(executionId, tenant(tenantId), ownerUserId)
                .orElseThrow(() -> new IllegalArgumentException("runtime run not found"));
    }

    /**
     * 覆盖记录 Run 的 token 用量与成本快照：终态 Run 拒绝写入，
     * 负数钳为 0，乐观锁版本递增、冲突时抛 IllegalStateException。
     *
     * @param id Run 标识
     * @param tenantId 租户校验条件
     * @param ownerUserId 所有者校验条件
     * @param promptTokens 输入 token 数
     * @param completionTokens 输出 token 数
     * @param estimated 用量是否为估算值（而非供应商回传）
     * @param costSnapshot 成本快照文本
     * @return 更新后的 Run
     */
    public AiRun recordUsage(
            String id,
            TenantId tenantId,
            long ownerUserId,
            long promptTokens,
            long completionTokens,
            boolean estimated,
            String costSnapshot) {
        AiRun current = requireRun(id, tenantId, ownerUserId);
        if (current.status() == AiRunStatus.COMPLETED
                || current.status() == AiRunStatus.FAILED
                || current.status() == AiRunStatus.CANCELLED) {
            throw new IllegalStateException("cannot record usage after run is terminal");
        }
        AiRun next =
                new AiRun(
                        current.id(),
                        current.tenantId(),
                        current.ownerUserId(),
                        current.appId(),
                        current.appVersionId(),
                        current.sourceType(),
                        current.sourceId(),
                        current.parentRunId(),
                        current.traceId(),
                        current.conversationId(),
                        current.generationId(),
                        current.executionId(),
                        current.model(),
                        current.promptHash(),
                        current.status(),
                        Math.max(0, promptTokens),
                        Math.max(0, completionTokens),
                        estimated,
                        costSnapshot,
                        current.createdAt(),
                        current.completedAt(),
                        current.errorCode(),
                        current.version() + 1,
                        current.lastEventSeq());
        if (runs.update(next, current.version()) != 1)
            throw new IllegalStateException("run usage was modified");
        return next;
    }

    /**
     * 为 Run 追加下一序号事件。
     *
     * @param run 目标 Run，取其租户与所有者做校验
     * @param type 事件类型
     * @param payload 事件 JSON 文本，为空时存 "{}"
     * @param redacted payload 是否已脱敏
     * @return 分配的事件序号
     */
    public long append(AiRun run, AiRunEventType type, String payload, boolean redacted) {
        long seq =
                runs.appendNextEvent(
                        run.id(),
                        run.tenantId(),
                        run.ownerUserId().value(),
                        type,
                        payload == null ? "{}" : payload,
                        redacted,
                        Instant.now());
        return seq;
    }

    /**
     * 为 Run 追加下一序号事件，并记录轮次、步骤与供应商请求关联标识便于追踪。
     *
     * @param run 目标 Run，取其租户与所有者做校验
     * @param type 事件类型
     * @param payload 事件 JSON 文本，为空时存 "{}"
     * @param redacted payload 是否已脱敏
     * @param turnId 对话轮次标识
     * @param stepId 步骤标识
     * @param providerRequestId 供应商请求标识
     * @return 分配的事件序号
     */
    public long append(
            AiRun run,
            AiRunEventType type,
            String payload,
            boolean redacted,
            String turnId,
            String stepId,
            String providerRequestId) {
        return runs.appendNextEvent(
                run.id(),
                run.tenantId(),
                run.ownerUserId().value(),
                type,
                payload == null ? "{}" : payload,
                redacted,
                Instant.now(),
                turnId,
                stepId,
                providerRequestId);
    }

    private String hash(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(
                                            (value == null ? "" : value)
                                                    .getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static TenantId tenant(TenantId tenantId) {
        return Objects.requireNonNull(tenantId, "tenantId must not be null");
    }
}
