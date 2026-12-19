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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 管理 AI Run 的创建、终态、事件、查询和用量记录；应用版本准入由 AiAppService 校验。
 */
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
     * 执行 AI Runtime 相关业务数据，并返回处理结果。
     *
     * @param context 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param source 用于完成本次业务处理的 source 参数。
     * @param sourceId 用于定位source的标识。
     * @param model 用于完成本次业务处理的 model 参数。
     * @param prompt 用于完成本次业务处理的 prompt 参数。
     * @return 返回 AI Runtime 相关操作生成的结果数据。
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
            } catch (RuntimeException ignored) {
            }
            throw eventFailure;
        }
        return running;
    }

    /**
     * 执行 AI Runtime 相关业务数据，并返回处理结果。
     *
     * @param id 用于定位目标业务对象的标识。
     * @param tenantId 当前操作涉及的租户标识。
     * @param ownerUserId 当前操作涉及的用户标识。
     * @param terminal 用于完成本次业务处理的 terminal 参数。
     * @param errorCode 用于完成本次业务处理的 errorCode 参数。
     * @return 返回 AI Runtime 相关操作生成的结果数据。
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
     * 执行 AI Runtime 相关业务数据，并返回处理结果。
     *
     * @param id 用于定位目标业务对象的标识。
     * @param tenantId 当前操作涉及的租户标识。
     * @param ownerUserId 当前操作涉及的用户标识。
     * @param afterSeq 用于完成本次业务处理的 afterSeq 参数。
     * @param limit 每页返回的数据数量。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    public List<AiRunEvent> events(
            String id, TenantId tenantId, long ownerUserId, long afterSeq, int limit) {
        return runs.events(
                id, tenant(tenantId), ownerUserId, afterSeq, Math.max(1, Math.min(limit, 1000)));
    }

    /**
     * 查询 AI Runtime 相关业务数据，并返回处理结果。
     *
     * @param tenantId 当前操作涉及的租户标识。
     * @param ownerUserId 当前操作涉及的用户标识。
     * @param limit 每页返回的数据数量。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    public List<AiRun> listRuns(TenantId tenantId, long ownerUserId, int limit) {
        return runs.list(tenant(tenantId), ownerUserId, limit);
    }

    /**
     * 获取并校验 AI Runtime 相关业务数据，并返回处理结果。
     *
     * @param id 用于定位目标业务对象的标识。
     * @param tenantId 当前操作涉及的租户标识。
     * @param ownerUserId 当前操作涉及的用户标识。
     * @return 返回 AI Runtime 相关操作生成的结果数据。
     */
    public AiRun requireRun(String id, TenantId tenantId, long ownerUserId) {
        return runs.find(id, tenant(tenantId), ownerUserId)
                .orElseThrow(() -> new IllegalArgumentException("run not found"));
    }

    /**
     * 获取并校验 AI Runtime 相关业务数据，并返回处理结果。
     *
     * @param generationId 用于定位generation的标识。
     * @param tenantId 当前操作涉及的租户标识。
     * @param ownerUserId 当前操作涉及的用户标识。
     * @return 返回 AI Runtime 相关操作生成的结果数据。
     */
    public AiRun requireGenerationRun(String generationId, TenantId tenantId, long ownerUserId) {
        return runs.findByGeneration(generationId, tenant(tenantId), ownerUserId)
                .orElseThrow(() -> new IllegalArgumentException("runtime run not found"));
    }

    /**
     * 执行 AI Runtime 相关业务数据，并返回处理结果。
     *
     * @param run 用于完成本次业务处理的 run 参数。
     * @param generationId 用于定位generation的标识。
     * @return 返回 AI Runtime 相关操作生成的结果数据。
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
     * 获取并校验 AI Runtime 相关业务数据，并返回处理结果。
     *
     * @param executionId 用于定位execution的标识。
     * @param tenantId 当前操作涉及的租户标识。
     * @param ownerUserId 当前操作涉及的用户标识。
     * @return 返回 AI Runtime 相关操作生成的结果数据。
     */
    public AiRun requireExecutionRun(String executionId, TenantId tenantId, long ownerUserId) {
        return runs.findByExecution(executionId, tenant(tenantId), ownerUserId)
                .orElseThrow(() -> new IllegalArgumentException("runtime run not found"));
    }

    /**
     * 执行 AI Runtime 相关业务数据，并返回处理结果。
     *
     * @param id 用于定位目标业务对象的标识。
     * @param tenantId 当前操作涉及的租户标识。
     * @param ownerUserId 当前操作涉及的用户标识。
     * @param promptTokens 用于完成本次业务处理的 promptTokens 参数。
     * @param completionTokens 用于完成本次业务处理的 completionTokens 参数。
     * @param estimated 用于完成本次业务处理的 estimated 参数。
     * @param costSnapshot 用于完成本次业务处理的 costSnapshot 参数。
     * @return 返回 AI Runtime 相关操作生成的结果数据。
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
     * 执行 AI Runtime 相关业务数据，并返回处理结果。
     *
     * @param run 用于完成本次业务处理的 run 参数。
     * @param type 用于完成本次业务处理的 type 参数。
     * @param payload 本次流程携带的事件或业务数据。
     * @param redacted 用于完成本次业务处理的 redacted 参数。
     * @return 返回 AI Runtime 相关操作生成的结果数据。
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
     * 执行 AI Runtime 相关业务数据，并返回处理结果。
     *
     * @param run 用于完成本次业务处理的 run 参数。
     * @param type 用于完成本次业务处理的 type 参数。
     * @param payload 本次流程携带的事件或业务数据。
     * @param redacted 用于完成本次业务处理的 redacted 参数。
     * @param turnId 用于定位turn的标识。
     * @param stepId 用于定位step的标识。
     * @param providerRequestId 用于定位provider的标识。
     * @return 返回 AI Runtime 相关操作生成的结果数据。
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
