package com.shiyu.ai.agent.contract.runtime;

import com.shiyu.ai.kernel.context.TenantId;

import java.time.Instant;
import java.util.Objects;

/**
 * AI 运行的事件流记录：运行过程中的节点、工具、模型等事件按 seq 单调递增落库，
 * 供运行回放、进度查询与审计；payload 为 JSON 文本，敏感内容写入前须脱敏并置 redacted。
 *
 * @param runId 所属运行标识，非空
 * @param tenantId 所属租户，非空
 * @param seq 事件序号，同一运行内从 1 单调递增
 * @param type 事件类型，非空
 * @param schemaVersion payload 结构版本，非正时归一为 1
 * @param turnId 轮次标识，可为 null
 * @param stepId 步骤标识，可为 null
 * @param parentEventSeq 父事件序号，必须小于 seq，可为 null
 * @param conversationId 关联会话标识，可为 null
 * @param generationId 关联生成标识，可为 null
 * @param executionId 关联 Agent 执行标识，可为 null
 * @param appId 关联 AI 应用标识，可为 null
 * @param appVersionId 关联应用版本标识，可为 null
 * @param providerRequestId 上游模型厂商请求标识，可为 null
 * @param traceId 链路追踪标识，可为 null
 * @param payload 事件载荷 JSON 文本，为 null 时归一为 "{}"
 * @param redacted payload 是否已脱敏
 * @param createdAt 事件时间，为 null 时取当前时刻
 */
public record AiRunEvent(
        String runId,
        TenantId tenantId,
        long seq,
        AiRunEventType type,
        int schemaVersion,
        String turnId,
        String stepId,
        Long parentEventSeq,
        String conversationId,
        String generationId,
        String executionId,
        String appId,
        String appVersionId,
        String providerRequestId,
        String traceId,
        String payload,
        boolean redacted,
        Instant createdAt) {
    /**
     * 精简构造：schemaVersion 固定 1，父序号取 seq-1（seq 为 1 时无父），
     * 其余关联标识留空，供只关心事件本体的写入方使用。
     *
     * @param runId 所属运行标识，非空
     * @param tenantId 所属租户，非空
     * @param seq 事件序号，同一运行内从 1 单调递增
     * @param type 事件类型，非空
     * @param payload 事件载荷 JSON 文本，为 null 时归一为 "{}"
     * @param redacted payload 是否已脱敏
     * @param createdAt 事件时间，为 null 时取当前时刻
     */
    public AiRunEvent(
            String runId,
            TenantId tenantId,
            long seq,
            AiRunEventType type,
            String payload,
            boolean redacted,
            Instant createdAt) {
        this(
                runId,
                tenantId,
                seq,
                type,
                1,
                null,
                null,
                seq > 1 ? seq - 1 : null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                payload,
                redacted,
                createdAt);
    }

    public AiRunEvent {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        if (runId == null || runId.isBlank() || seq <= 0 || type == null)
            throw new IllegalArgumentException("run event identity is required");
        if (schemaVersion <= 0) schemaVersion = 1;
        if (parentEventSeq != null && (parentEventSeq <= 0 || parentEventSeq >= seq)) {
            throw new IllegalArgumentException("parent event sequence must precede the event");
        }
        payload = payload == null ? "{}" : payload;
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }
}
