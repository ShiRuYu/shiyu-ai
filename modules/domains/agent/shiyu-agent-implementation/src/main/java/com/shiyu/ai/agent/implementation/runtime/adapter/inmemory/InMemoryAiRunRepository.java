package com.shiyu.ai.agent.implementation.runtime.adapter.inmemory;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.kernel.context.TenantId;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * AI 运行及其事件流的内存仓储：运行与每个运行的事件列表存于 ConcurrentHashMap，事件追加
 * 在该运行的列表上同步以保证序号连续；出现终态事件后拒绝追加，相同终态的重复追加幂等
 * 返回原序号。数据不落盘。
 */
public class InMemoryAiRunRepository implements AiRunRepository {
    private final Map<String, AiRun> runs = new ConcurrentHashMap<>();
    private final Map<String, List<AiRunEvent>> events = new ConcurrentHashMap<>();
    private static final Comparator<AiRun> NEWEST_FIRST =
            Comparator.comparing(AiRun::createdAt).reversed().thenComparing(AiRun::id);

    /**
     * 以运行 id 为键存入运行；id 已存在时抛 IllegalStateException，不覆盖。
     *
     * @param run 待存入的运行快照
     */
    @Override
    public void insert(AiRun run) {
        if (runs.putIfAbsent(run.id(), run) != null)
            throw new IllegalStateException("run already exists");
    }

    /**
     * 按运行 id 查运行，并校验租户与属主匹配。
     *
     * @param id 运行 id
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @return 命中的运行；不存在或租户、属主不符时为 empty
     */
    @Override
    public Optional<AiRun> find(String id, TenantId tenantId, long ownerUserId) {
        return Optional.ofNullable(runs.get(id))
                .filter(
                        r ->
                                r.tenantId().equals(requireTenant(tenantId))
                                        && r.ownerUserId().value() == ownerUserId);
    }

    /**
     * 列出某属主的运行，按创建时间倒序、id 升序。
     *
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @param limit 期望条数，钳制到 1..500
     * @return 运行列表，无匹配时为空列表
     */
    @Override
    public List<AiRun> list(TenantId tenantId, long ownerUserId, int limit) {
        return runs.values().stream()
                .filter(
                        r ->
                                r.tenantId().equals(requireTenant(tenantId))
                                        && r.ownerUserId().value() == ownerUserId)
                .sorted(NEWEST_FIRST)
                .limit(Math.max(1, Math.min(limit, 500)))
                .toList();
    }

    /**
     * 按 generationId 查运行并校验租户与属主，多条命中时取创建时间最新的一条。
     *
     * @param generationId 关联的生成任务 id
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @return 命中的运行；无匹配时为 empty
     */
    @Override
    public Optional<AiRun> findByGeneration(
            String generationId, TenantId tenantId, long ownerUserId) {
        return runs.values().stream()
                .filter(
                        r ->
                                r.tenantId().equals(requireTenant(tenantId))
                                        && r.ownerUserId().value() == ownerUserId
                                        && java.util.Objects.equals(r.generationId(), generationId))
                .sorted(NEWEST_FIRST)
                .findFirst();
    }

    /**
     * 把 generation 绑定到运行：运行不存在抛 IllegalArgumentException，已绑定时返回 0 不覆盖；
     * 否则复制运行写入 generationId 且 version 加一，再经乐观锁 update 落存。
     *
     * @param runId 运行 id
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @param generationId 待绑定的生成任务 id
     * @return 1 表示已绑定；0 表示已绑定或版本冲突
     */
    @Override
    public int linkGeneration(
            String runId, TenantId tenantId, long ownerUserId, String generationId) {
        AiRun current =
                find(runId, tenantId, ownerUserId)
                        .orElseThrow(() -> new IllegalArgumentException("run not found"));
        if (current.generationId() != null) return 0;
        AiRun linked =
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
                        generationId,
                        current.executionId(),
                        current.model(),
                        current.promptHash(),
                        current.status(),
                        current.promptTokens(),
                        current.completionTokens(),
                        current.estimatedUsage(),
                        current.costSnapshot(),
                        current.createdAt(),
                        current.completedAt(),
                        current.errorCode(),
                        current.version() + 1,
                        current.lastEventSeq());
        return update(linked, current.version());
    }

    /**
     * 按 executionId 查运行并校验租户与属主，多条命中时取创建时间最新的一条。
     *
     * @param executionId 关联的图执行 id
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @return 命中的运行；无匹配时为 empty
     */
    @Override
    public Optional<AiRun> findByExecution(
            String executionId, TenantId tenantId, long ownerUserId) {
        return runs.values().stream()
                .filter(
                        r ->
                                r.tenantId().equals(requireTenant(tenantId))
                                        && r.ownerUserId().value() == ownerUserId
                                        && java.util.Objects.equals(r.executionId(), executionId))
                .sorted(NEWEST_FIRST)
                .findFirst();
    }

    /**
     * 在该运行事件列表的锁内做版本 CAS：存量 version 等于 expectedVersion 时整体替换为 run。
     *
     * @param run 含新状态与新版本号的运行快照
     * @param expectedVersion 替换前应匹配的存量版本号
     * @return 1 表示已替换；0 表示运行不存在或版本不符
     */
    @Override
    public int update(AiRun run, long expectedVersion) {
        List<AiRunEvent> stream = events.computeIfAbsent(run.id(), ignored -> new ArrayList<>());
        synchronized (stream) {
            boolean[] replaced = {false};
            runs.computeIfPresent(
                    run.id(),
                    (id, current) -> {
                        if (current.version() != expectedVersion) return current;
                        replaced[0] = true;
                        return run;
                    });
            return replaced[0] ? 1 : 0;
        }
    }

    @Override
    public AiRun finishGenerationRun(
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

    @Override
    public AiRun finishGenerationRun(
            String id,
            TenantId tenantId,
            long ownerUserId,
            AiRunStatus terminal,
            String errorCode,
            List<AiRunEventType> precedingEvents,
            String turnId,
            String stepId,
            String errorDetail) {
        List<AiRunEvent> stream = events.computeIfAbsent(id, ignored -> new ArrayList<>());
        synchronized (stream) {
            AiRun previous = find(id, tenantId, ownerUserId)
                    .orElseThrow(() -> new IllegalArgumentException("run not found"));
            List<AiRunEvent> previousEvents = new ArrayList<>(stream);
            try {
                return AiRunRepository.super.finishGenerationRun(
                        id, tenantId, ownerUserId, terminal, errorCode,
                        precedingEvents, turnId, stepId, errorDetail);
            } catch (RuntimeException failure) {
                runs.put(id, previous);
                stream.clear();
                stream.addAll(previousEvents);
                if (previousEvents.isEmpty()) events.remove(id, stream);
                throw failure;
            }
        }
    }

    /**
     * 按预期版本更新运行终态并追加事件；事件追加失败时恢复原运行和事件流。
     *
     * @param run 包含目标终态的运行快照
     * @param expectedVersion 更新前应匹配的运行版本
     * @param eventType 追加到运行事件流的终态事件类型
     * @param payload 终态事件携带的序列化内容
     * @param redacted 事件内容是否已经脱敏
     * @return 携带最新事件序号的运行快照
     */
    @Override
    public AiRun updateTerminalAndAppend(
            AiRun run,
            long expectedVersion,
            AiRunEventType eventType,
            String payload,
            boolean redacted) {
        AiRun previous =
                find(run.id(), run.tenantId(), run.ownerUserId().value())
                        .orElseThrow(() -> new IllegalArgumentException("run not found"));
        List<AiRunEvent> stream = events.computeIfAbsent(run.id(), ignored -> new ArrayList<>());
        synchronized (stream) {
            List<AiRunEvent> previousEvents = new ArrayList<>(stream);
            if (update(run, expectedVersion) != 1)
                throw new IllegalStateException("run was modified");
            try {
                long seq =
                        appendNextEvent(
                                run.id(),
                                run.tenantId(),
                                run.ownerUserId().value(),
                                eventType,
                                payload,
                                redacted,
                                Instant.now());
                return run.withLastEventSeq(seq);
            } catch (RuntimeException failure) {
                runs.put(run.id(), previous);
                stream.clear();
                stream.addAll(previousEvents);
                if (previousEvents.isEmpty()) events.remove(run.id(), stream);
                throw failure;
            }
        }
    }

    /**
     * 不带轮次、步骤与供应商请求关联地追加下一事件，委托十参重载完成序号分配与终态校验。
     *
     * @param runId 运行 id
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @param type 事件类型
     * @param payload 事件序列化内容，为空时按 {} 处理
     * @param redacted 事件内容是否已脱敏
     * @param createdAt 事件时间，原样保存
     * @return 分配的事件序号；已终态且为相同终态重复追加时返回原终态序号
     */
    @Override
    public long appendNextEvent(
            String runId,
            TenantId tenantId,
            long ownerUserId,
            AiRunEventType type,
            String payload,
            boolean redacted,
            Instant createdAt) {
        return appendNextEvent(
                runId, tenantId, ownerUserId, type, payload, redacted, createdAt, null, null, null);
    }

    /**
     * 在运行事件列表的锁内以现有条数+1 分配序号追加事件，并把运行的 lastEventSeq 推进到该序号；
     * 事件的会话、generation、execution、应用与 trace 字段从运行复制，父序号为 seq-1（首事件为空）。
     * 已有终态事件时：相同终态、相同 payload 与相同脱敏标记视为幂等返回原序号，其余抛
     * IllegalStateException；运行不存在或不属于该属主抛 IllegalArgumentException。
     *
     * @param runId 运行 id
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @param type 事件类型
     * @param payload 事件序列化内容，为空时按 {} 处理
     * @param redacted 事件内容是否已脱敏
     * @param createdAt 事件时间，原样保存
     * @param turnId 所属对话轮次 id，可为空
     * @param stepId 所属步骤 id，可为空
     * @param providerRequestId 模型供应商请求 id，可为空
     * @return 分配的事件序号，幂等重复终态时为原终态序号
     */
    @Override
    public long appendNextEvent(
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
        find(runId, tenantId, ownerUserId)
                .orElseThrow(() -> new IllegalArgumentException("run not found"));
        String normalizedPayload = payload == null ? "{}" : payload;
        List<AiRunEvent> stream = events.computeIfAbsent(runId, ignored -> new ArrayList<>());
        synchronized (stream) {
            AiRunEvent terminal =
                    stream.stream()
                            .filter(
                                    event ->
                                            event.type() == AiRunEventType.RUN_COMPLETED
                                                    || event.type() == AiRunEventType.RUN_FAILED
                                                    || event.type() == AiRunEventType.RUN_CANCELLED)
                            .findFirst()
                            .orElse(null);
            if (terminal != null) {
                if (type == terminal.type()) {
                    if (!java.util.Objects.equals(terminal.payload(), normalizedPayload)
                            || terminal.redacted() != redacted) {
                        throw new IllegalStateException(
                                "run already has a different terminal event");
                    }
                    runs.computeIfPresent(
                            runId,
                            (id, current) -> current.withLastEventSeq(terminal.seq()));
                    return terminal.seq();
                }
                throw new IllegalStateException("run is already terminal");
            }
            long seq = stream.size() + 1L;
            AiRun run = find(runId, tenantId, ownerUserId).orElseThrow();
            AiRunEvent event =
                    new AiRunEvent(
                            runId,
                            tenantId,
                            seq,
                            type,
                            1,
                            turnId,
                            stepId,
                            seq > 1 ? seq - 1 : null,
                            run.conversationId(),
                            run.generationId(),
                            run.executionId(),
                            run.appId(),
                            run.appVersionId(),
                            providerRequestId,
                            run.traceId(),
                            normalizedPayload,
                            redacted,
                            createdAt);
            stream.add(event);
            runs.computeIfPresent(
                    runId,
                    (id, current) ->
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
                                    current.promptTokens(),
                                    current.completionTokens(),
                                    current.estimatedUsage(),
                                    current.costSnapshot(),
                                    current.createdAt(),
                                    current.completedAt(),
                                    current.errorCode(),
                                    current.version(),
                                    seq));
            return seq;
        }
    }

    /**
     * 按事件自带序号追加：运行不存在或租户不符抛 IllegalArgumentException；同 seq 已存在且类型、
     * payload、脱敏标记一致时幂等返回该 seq，不一致抛 IllegalStateException；已有终态事件或
     * seq 不等于现有条数+1 时抛 IllegalStateException。成功后推进运行的 lastEventSeq。
     *
     * @param event 待追加事件，其 seq 为期望序号
     * @return 事件序号 event.seq()
     */
    @Override
    public long appendEvent(AiRunEvent event) {
        AiRun run = runs.get(event.runId());
        if (run == null || !run.tenantId().equals(requireTenant(event.tenantId()))) {
            throw new IllegalArgumentException("run not found");
        }
        List<AiRunEvent> stream =
                events.computeIfAbsent(event.runId(), ignored -> new ArrayList<>());
        synchronized (stream) {
            AiRunEvent existing =
                    stream.stream().filter(e -> e.seq() == event.seq()).findFirst().orElse(null);
            if (existing != null) {
                if (existing.type() != event.type()
                        || !java.util.Objects.equals(existing.payload(), event.payload())
                        || existing.redacted() != event.redacted()) {
                    throw new IllegalStateException(
                            "event sequence already contains a different payload");
                }
                return event.seq();
            }
            if (stream.stream()
                    .anyMatch(
                            e ->
                                    e.type() == AiRunEventType.RUN_COMPLETED
                                            || e.type() == AiRunEventType.RUN_FAILED
                                            || e.type() == AiRunEventType.RUN_CANCELLED)) {
                throw new IllegalStateException("run is already terminal");
            }
            long expected = stream.size() + 1L;
            if (event.seq() != expected)
                throw new IllegalStateException("run event sequence must be contiguous");
            stream.add(event);
            runs.computeIfPresent(
                    event.runId(), (id, current) -> current.withLastEventSeq(event.seq()));
            return event.seq();
        }
    }

    /**
     * 校验运行存在且属于该租户与属主（否则抛 IllegalArgumentException），取事件列表快照后按
     * seq 升序返回 seq 大于 afterSeq 的事件。
     *
     * @param runId 运行 id
     * @param tenantId 租户，不能为空
     * @param ownerUserId 属主用户 id
     * @param afterSeq 起始序号（不含），断点续读时传已收到的最大 seq
     * @param limit 期望条数，钳制到 1..100000
     * @return 事件列表，无匹配时为空列表
     */
    @Override
    public List<AiRunEvent> events(
            String runId, TenantId tenantId, long ownerUserId, long afterSeq, int limit) {
        find(runId, tenantId, ownerUserId)
                .orElseThrow(() -> new IllegalArgumentException("run not found"));
        List<AiRunEvent> stream = events.get(runId);
        List<AiRunEvent> snapshot;
        if (stream == null) {
            snapshot = List.of();
        } else {
            synchronized (stream) {
                snapshot = new ArrayList<>(stream);
            }
        }
        return snapshot.stream()
                .filter(e -> e.seq() > afterSeq)
                .sorted(Comparator.comparingLong(AiRunEvent::seq))
                .limit(Math.max(1, Math.min(limit, 100_000)))
                .toList();
    }

    private static TenantId requireTenant(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId is required");
        return tenantId;
    }
}
