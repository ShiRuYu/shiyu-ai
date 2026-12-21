package com.shiyu.ai.agent.contract.runtime;

import com.shiyu.ai.kernel.context.TenantId;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * AI 运行记录（{@link AiRun}）及其事件流的持久化端口。所有读写都以
 * （租户、所有者用户）为隔离边界，跨租户或跨用户一律视为不存在；
 * 事件按单调递增的 seq 追加，运行记录更新走 version 乐观锁。
 */
public interface AiRunRepository {
    /**
     * 保存 AI 运行记录。
     *
     * @param run 运行记录。
     */
    void insert(AiRun run);

    /**
     * 根据运行标识、租户和所有者查询 AI 运行记录。
     *
     * @param id 运行记录标识
     * @param tenantId 记录所属租户，与 ownerUserId 一起限定可见范围，跨租户视为不存在。
     * @param ownerUserId 所有者用户标识。
     *
     * @return 匹配结果；不存在时返回空。
     */
    Optional<AiRun> find(String id, TenantId tenantId, long ownerUserId);

    /**
     * 列出该用户最近的运行记录，按创建时间倒序。
     *
     * @param tenantId 只列该租户下的运行记录
     * @param ownerUserId 所有者用户标识
     * @param limit 最多返回条数，实现内收敛到 1..500
     * @return 运行记录列表，无记录时为空列表
     */
    List<AiRun> list(TenantId tenantId, long ownerUserId, int limit);

    /**
     * 根据生成记录标识查询关联的 AI 运行记录。
     *
     * @param generationId 生成记录标识。
     * @param tenantId 生成记录所属租户，跨租户不返回关联运行。
     * @param ownerUserId 所有者用户标识。
     *
     * @return 匹配结果；不存在时返回空。
     */
    Optional<AiRun> findByGeneration(String generationId, TenantId tenantId, long ownerUserId);

    /**
     * 将 AI 运行记录与生成记录关联。
     *
     * @param runId 运行记录标识。
     * @param tenantId 运行记录所属租户，不匹配时不更新。
     * @param ownerUserId 所有者用户标识。
     * @param generationId 生成记录标识。
     *
     * @return 更新行数；记录不存在或不属于该租户/用户时为 0
     */
    int linkGeneration(String runId, TenantId tenantId, long ownerUserId, String generationId);

    /**
     * 根据执行记录标识查询关联的 AI 运行记录。
     *
     * @param executionId 执行记录标识。
     * @param tenantId 执行记录所属租户，跨租户不返回关联运行。
     * @param ownerUserId 所有者用户标识。
     *
     * @return 匹配结果；不存在时返回空。
     */
    Optional<AiRun> findByExecution(String executionId, TenantId tenantId, long ownerUserId);

    /**
     * 按期望版本更新 AI 运行记录。
     *
     * @param run 运行记录。
     * @param expectedVersion 期望版本号。
     *
     * @return 更新行数；版本不匹配（已被并发修改）时为 0
     */
    int update(AiRun run, long expectedVersion);

    /**
     * 更新终态运行记录并追加对应事件。
     *
     * @param run 已置为终态的运行记录
     * @param expectedVersion 期望的当前版本号，乐观锁校验用
     * @param eventType 终态事件类型（RUN_COMPLETED/RUN_FAILED/RUN_CANCELLED）
     * @param payload 事件载荷 JSON，为 null 时按空对象写入
     * @param redacted 载荷是否已脱敏
     * @return lastEventSeq 已更新为终态事件序号的运行记录
     */
    default AiRun updateTerminalAndAppend(
            AiRun run,
            long expectedVersion,
            AiRunEventType eventType,
            String payload,
            boolean redacted) {
        if (update(run, expectedVersion) != 1) throw new IllegalStateException("run was modified");
        long seq =
                appendNextEvent(
                        run.id(),
                        run.tenantId(),
                        run.ownerUserId().value(),
                        eventType,
                        payload == null ? "{}" : payload,
                        redacted,
                        Instant.now());
        return run.withLastEventSeq(seq);
    }

    /**
     * 按生成终态完成关联运行记录，并追加对应的终态事件。
     *
     * @param id 运行记录标识。
     * @param tenantId 运行记录所属租户，跨租户视为不存在。
     * @param ownerUserId 所有者用户标识。
     * @param terminal 目标终态（COMPLETED/FAILED/CANCELLED）
     * @param errorCode 失败或取消原因码，写入记录与终态事件载荷，可为空
     * @param precedingEvents 置终态前先追加的事件类型（如模型完成），可为空
     * @param turnId 终态及前置事件所属轮次标识，可为空
     * @param stepId 终态及前置事件所属步骤标识，可为空
     * @return 已置终态的运行记录；已是同一终态且终态事件一致时幂等返回原记录，
     *         已是不同终态时抛 {@link IllegalStateException}
     */
    default AiRun finishGenerationRun(
            String id,
            TenantId tenantId,
            long ownerUserId,
            AiRunStatus terminal,
            String errorCode,
            List<AiRunEventType> precedingEvents,
            String turnId,
            String stepId) {
        return finishGenerationRun(
                id, tenantId, ownerUserId, terminal, errorCode, precedingEvents, turnId, stepId,
                null);
    }

    /**
     * 同八参终态完成，另把可公开的错误文案写入终态事件载荷（errorMessage），
     * 使 Trace 能直接看到失败原因，而不只有错误码。
     *
     * @param errorDetail 可公开错误文案，可为空；调用方须先脱敏
     * @return 已置终态的运行记录
     */
    default AiRun finishGenerationRun(
            String id,
            TenantId tenantId,
            long ownerUserId,
            AiRunStatus terminal,
            String errorCode,
            List<AiRunEventType> precedingEvents,
            String turnId,
            String stepId,
            String errorDetail) {
        AiRun current =
                find(id, tenantId, ownerUserId)
                        .orElseThrow(() -> new IllegalArgumentException("run not found"));
        AiRunEventType eventType =
                terminal == AiRunStatus.COMPLETED
                        ? AiRunEventType.RUN_COMPLETED
                        : terminal == AiRunStatus.CANCELLED
                                ? AiRunEventType.RUN_CANCELLED
                                : AiRunEventType.RUN_FAILED;
        String payload = terminalPayload(errorCode, errorDetail);
        if (current.status() == terminal) {
            long seq = current.lastEventSeq();
            if (seq > 0) {
                List<AiRunEvent> lastEvent = events(id, tenantId, ownerUserId, seq - 1, 1);
                if (!lastEvent.isEmpty()) {
                    AiRunEvent event = lastEvent.getFirst();
                    if (event.seq() == seq
                            && event.type() == eventType
                            && java.util.Objects.equals(event.payload(), payload)
                            && event.redacted()) {
                        return current;
                    }
                }
            }
            long appendedSeq = appendNextEvent(
                    id, tenantId, ownerUserId, eventType, payload,
                    true, Instant.now(), turnId, stepId, null);
            return current.withLastEventSeq(appendedSeq);
        }
        if (current.status() == AiRunStatus.COMPLETED
                || current.status() == AiRunStatus.FAILED
                || current.status() == AiRunStatus.CANCELLED) {
            throw new IllegalStateException("run already has a different terminal status");
        }
        AiRun transitioned = current.transition(terminal);
        AiRun next =
                new AiRun(
                        transitioned.id(), transitioned.tenantId(), transitioned.ownerUserId(),
                        transitioned.appId(), transitioned.appVersionId(), transitioned.sourceType(),
                        transitioned.sourceId(), transitioned.parentRunId(), transitioned.traceId(),
                        transitioned.conversationId(), transitioned.generationId(), transitioned.executionId(),
                        transitioned.model(), transitioned.promptHash(), transitioned.status(),
                        transitioned.promptTokens(), transitioned.completionTokens(), transitioned.estimatedUsage(),
                        transitioned.costSnapshot(), transitioned.createdAt(), transitioned.completedAt(), errorCode,
                        transitioned.version(), transitioned.lastEventSeq());
        for (AiRunEventType event : precedingEvents == null ? List.<AiRunEventType>of() : precedingEvents) {
            appendNextEvent(id, tenantId, ownerUserId, event, "{}", true, Instant.now(), turnId, stepId, null);
        }
        return updateTerminalAndAppend(next, current.version(), eventType, payload, true);
    }

    /**
     * 将终态错误码转为经过转义的 JSON 事件载荷。
     *
     * @param errorCode 可为空的终态错误码
     *
     * @return 包含错误码的 JSON 对象；无错误码时返回空对象
     */
    private static String terminalPayload(String errorCode, String errorDetail) {
        if (errorCode == null && (errorDetail == null || errorDetail.isBlank())) return "{}";
        StringBuilder payload = new StringBuilder("{");
        boolean first = true;
        if (errorCode != null) {
            payload.append("\"errorCode\":\"");
            appendEscaped(payload, errorCode);
            payload.append("\"");
            first = false;
        }
        if (errorDetail != null && !errorDetail.isBlank()) {
            if (!first) payload.append(",");
            payload.append("\"errorMessage\":\"");
            appendEscaped(payload, errorDetail);
            payload.append("\"");
        }
        return payload.append("}").toString();
    }

    private static void appendEscaped(StringBuilder payload, String value) {
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '\\' -> payload.append("\\\\");
                case '"' -> payload.append("\\\"");
                case '\b' -> payload.append("\\b");
                case '\f' -> payload.append("\\f");
                case '\n' -> payload.append("\\n");
                case '\r' -> payload.append("\\r");
                case '\t' -> payload.append("\\t");
                default -> {
                    if (ch < 0x20) {
                        payload.append(String.format("\\u%04x", (int) ch));
                    } else {
                        payload.append(ch);
                    }
                }
            }
        }
    }

    /**
     * 为运行记录追加下一个事件并分配序号。
     *
     * @param runId 运行记录标识
     * @param tenantId 运行记录所属租户，事件只追加到该租户的运行
     * @param ownerUserId 所有者用户标识
     * @param type 事件类型
     * @param payload 事件载荷 JSON，为 null 时按空对象写入
     * @param redacted 载荷是否已脱敏
     * @param createdAt 事件发生时间
     * @return 分配的事件序号；默认实现未接数据库序号分配时抛
     *         {@link UnsupportedOperationException}，由持久化实现覆写
     */
    default long appendNextEvent(
            String runId,
            TenantId tenantId,
            long ownerUserId,
            AiRunEventType type,
            String payload,
            boolean redacted,
            Instant createdAt) {
        throw new UnsupportedOperationException(
                "database event sequence allocation is not configured");
    }

    /**
     * 为运行记录追加下一个事件并分配序号，附带轮次/步骤/供应商请求关联标识。
     * 已有终态事件时拒绝再追加非终态事件；重复追加同一终态事件幂等返回原序号。
     * 默认实现转调七参版本并丢弃三个关联标识，持久化实现应覆写以落库。
     *
     * @param runId 运行记录标识，不存在或不属于该租户/用户时抛 {@link IllegalArgumentException}
     * @param tenantId 运行记录所属租户，与 ownerUserId 一起校验归属
     * @param ownerUserId 所有者用户标识
     * @param type 事件类型
     * @param payload 事件载荷 JSON，为 null 时按空对象写入
     * @param redacted 载荷是否已脱敏
     * @param createdAt 事件发生时间
     * @param turnId 所属对话轮次标识，可为空
     * @param stepId 所属执行步骤标识，可为空
     * @param providerRequestId 模型供应商请求标识，可为空
     * @return 分配的事件序号（该运行内从 1 单调递增）
     */
    default long appendNextEvent(
            String runId,
            TenantId tenantId,
            long ownerUserId,
            AiRunEventType type,
            String payload,
            boolean redacted,
            Instant createdAt,
            String turnId,
            String stepId,
            String providerRequestId) {
        return appendNextEvent(runId, tenantId, ownerUserId, type, payload, redacted, createdAt);
    }

    /**
     * 按事件自带的 seq 追加事件（回放/迁移用），同 seq 已有相同事件时幂等，
     * 内容不一致时抛 {@link IllegalStateException}。
     *
     * @param event 待追加事件，含运行标识、租户与序号
     * @return 事件序号
     */
    long appendEvent(AiRunEvent event);

    /**
     * 增量拉取运行事件，供断点续读或流式回放。
     *
     * @param runId 运行记录标识，不存在或不属于该租户/用户时抛 {@link IllegalArgumentException}
     * @param tenantId 运行记录所属租户，跨租户拒绝拉取
     * @param ownerUserId 所有者用户标识
     * @param afterSeq 只返回序号严格大于此值的事件，首次拉取传 0
     * @param limit 最多返回条数
     * @return 按 seq 升序的事件列表，无新事件时为空列表
     */
    List<AiRunEvent> events(
            String runId, TenantId tenantId, long ownerUserId, long afterSeq, int limit);
}
