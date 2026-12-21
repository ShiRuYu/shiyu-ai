package com.shiyu.ai.memory.implementation.domain.magma.service;
import com.shiyu.ai.memory.implementation.domain.magma.model.MemoryRetrievalResult;
import com.shiyu.ai.memory.implementation.domain.magma.model.MemoryRetrievalTrace;
import com.shiyu.ai.memory.implementation.domain.magma.port.MagmaMemoryRepository;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemoryAccessPolicy;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemoryAccessRequest;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemoryGovernancePort;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemorySemanticIndex;
import com.shiyu.ai.memory.implementation.domain.magma.port.MemorySemanticIndexUnavailableException;
import com.shiyu.ai.common.foundation.tx.TransactionHook;
import com.shiyu.ai.common.foundation.tx.TransactionHookExecutor;
import com.shiyu.ai.common.foundation.utils.TokenEstimator;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.memory.contract.api.MemoryIngestionPort;
import com.shiyu.ai.memory.contract.api.MemoryQueryPort;
import com.shiyu.ai.memory.contract.model.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * MAGMA 记忆的领域服务，同时实现写入、检索与治理三个端口。写入在同一事务内
 * 落事件与时序边，语义索引与整理入队尽力而为；检索把语义召回与关键词命中
 * 以 RRF 融合取锚点，再沿关系图 beam 扩展，并落检索追踪；治理操作先经访问
 * 策略校验。未配置访问策略时 fail-closed，拒绝一切读取。
 */
public class MagmaMemoryService
        implements MemoryIngestionPort, MemoryQueryPort, MemoryGovernancePort {
    private static final Logger log = LoggerFactory.getLogger(MagmaMemoryService.class);
    /**
     * 事件、关系边、整理任务与检索追踪的持久化端口。
     */
    private final MagmaMemoryRepository repository;
    /**
     * 语义向量索引：写入时尽力而为，检索时不可用则明确报错。
     */
    private final MemorySemanticIndex semanticIndex;
    /**
     * 读取授权判定；未配置时为拒绝全部读取的 DENY_ALL。
     */
    private final MemoryAccessPolicy accessPolicy;

    /**
     * 未配置访问策略时的默认策略：fail-closed，拒绝一切读取。
     *
     * <p>记忆是租户内的敏感数据，没有显式授权规则时默认放行等于越权；
     * 只有显式配置 {@link MemoryAccessPolicy} Bean 才放行。
     */
    private static final MemoryAccessPolicy DENY_ALL = request -> false;

    public MagmaMemoryService(MagmaMemoryRepository repository, MemorySemanticIndex semanticIndex) {
        this(repository, semanticIndex, null);
    }

    public MagmaMemoryService(
            MagmaMemoryRepository repository,
            MemorySemanticIndex semanticIndex,
            MemoryAccessPolicy accessPolicy) {
        this.repository = repository;
        this.semanticIndex = semanticIndex;
        if (accessPolicy == null) {
            log.warn(
                    "no MemoryAccessPolicy configured; memory reads are denied by default"
                            + " (fail-closed). Configure a MemoryAccessPolicy bean to allow reads.");
            this.accessPolicy = DENY_ALL;
        } else {
            this.accessPolicy = accessPolicy;
        }
    }

    /**
     * 事件入库、时序边、入队整理在同一个事务里：中途失败整体回滚，
     * 不留“事件已入库、边没建上”的半完成态。语义索引与入队失败仍是
     * best-effort（方法内已捕获），不触发回滚。
     */
    @Override
    @Transactional
    public MemoryEvent ingest(IngestMemoryCommand command) {
        TenantId tenantId = command.tenantId();
        MemoryEventStatus status =
                command.confirmationPolicy().initialStatus(command.confidence());
        Instant now = Instant.now();
        MemoryEvent event =
                new MemoryEvent(
                        UUID.randomUUID().toString(),
                        tenantId,
                        command.namespace(),
                        command.subjectType(),
                        command.subjectId(),
                        command.eventType(),
                        command.content(),
                        command.occurredAt(),
                        command.sourceType(),
                        command.sourceId(),
                        command.attributes(),
                        command.confidence(),
                        command.importance(),
                        status,
                        command.confirmationPolicy(),
                        now,
                        now);
        MemoryEvent previous =
                repository
                        .findPreviousEvent(
                                tenantId,
                                command.namespace(),
                                command.subjectType(),
                                command.subjectId(),
                                command.occurredAt())
                        .orElse(null);
        MemoryEvent next =
                repository
                        .findNextEvent(
                                tenantId,
                                command.namespace(),
                                command.subjectType(),
                                command.subjectId(),
                                command.occurredAt())
                        .orElse(null);
        repository.insertEvent(event);
        if (previous != null && !previous.id().equals(event.id())) {
            insertTemporalEdgeIfMissing(
                    tenantId, previous.id(), event.id(), MemoryRelationType.after, event.sourceId(), now);
        }
        if (next != null && !next.id().equals(event.id())) {
            insertTemporalEdgeIfMissing(
                    tenantId, event.id(), next.id(), MemoryRelationType.before, event.sourceId(), now);
        }
        try {
            semanticIndex.upsert(event);
        } catch (RuntimeException ex) {
            log.warn(
                    "memory semantic index unavailable; event remains durable:"
                            + " tenantId={}, eventId={}, namespace={}",
                    tenantId,
                    event.id(),
                    event.namespace(),
                    ex);
        }
        try {
            repository.enqueueConsolidation(tenantId, event.id());
        } catch (RuntimeException ex) {
            log.warn(
                    "memory consolidation enqueue failed: tenantId={}, eventId={}, namespace={}",
                    tenantId,
                    event.id(),
                    event.namespace(),
                    ex);
        }
        return event;
    }

    private void insertTemporalEdgeIfMissing(
            TenantId tenantId,
            String sourceId,
            String targetId,
            MemoryRelationType relation,
            String evidence,
            Instant createdAt) {
        boolean exists =
                repository.findEdges(tenantId, sourceId, GraphType.TEMPORAL, 200).stream()
                        .anyMatch(
                                edge ->
                                        sourceId.equals(edge.sourceNodeId())
                                                && targetId.equals(edge.targetNodeId())
                                                && relation == edge.relationType());
        if (!exists)
            repository.insertEdge(
                    new MemoryEdge(
                            UUID.randomUUID().toString(),
                            tenantId,
                            sourceId,
                            targetId,
                            GraphType.TEMPORAL,
                            relation,
                            true,
                            1.0d,
                            1.0d,
                            EdgeOrigin.RULE,
                            evidence,
                            true,
                            createdAt));
    }

    /**
     * 确认事件生效：仅 CANDIDATE 可转 ACTIVE，ACTIVE 幂等，终态
     * SUPERSEDED/REVOKED 拒绝（不可复活）。状态转移走仓储 CAS，
     * 与并发 revoke/supersede 只有一个成功；语义索引在事务提交后刷新，
     * 回滚时不留幻影索引。
     */
    @Transactional
    public void confirm(
            TenantId tenantId, String eventId, String requesterSubjectType, String requesterSubjectId) {
        MemoryEvent event =
                requireEvent(tenantId, eventId, requesterSubjectType, requesterSubjectId);
        requireTransition(event, MemoryEventStatus.ACTIVE,
                Set.of(MemoryEventStatus.CANDIDATE, MemoryEventStatus.ACTIVE));
        transitionOrThrow(
                tenantId,
                eventId,
                Set.of(MemoryEventStatus.CANDIDATE, MemoryEventStatus.ACTIVE),
                MemoryEventStatus.ACTIVE);
        if (event.status() != MemoryEventStatus.ACTIVE) {
            MemoryEvent confirmed =
                    new MemoryEvent(
                            event.id(), event.tenantId(), event.namespace(), event.subjectType(),
                            event.subjectId(), event.eventType(), event.content(), event.occurredAt(),
                            event.sourceType(), event.sourceId(), event.attributes(), event.confidence(),
                            event.importance(), MemoryEventStatus.ACTIVE, event.confirmationPolicy(),
                            event.createdAt(), Instant.now());
            afterCommit(
                    () -> {
                        try {
                            semanticIndex.upsert(confirmed);
                        } catch (RuntimeException ex) {
                            log.warn(
                                    "memory semantic confirmation index update failed:"
                                            + " tenantId={}, eventId={}, namespace={}",
                                    tenantId,
                                    eventId,
                                    event.namespace(),
                                    ex);
                        }
                    });
        }
    }

    /**
     * 撤销事件：CANDIDATE/ACTIVE 可转 REVOKED，REVOKED 幂等，
     * SUPERSEDED 终态拒绝。状态 CAS 与边停用同一事务，索引删除在提交后执行。
     */
    @Transactional
    public void revoke(
            TenantId tenantId, String eventId, String requesterSubjectType, String requesterSubjectId) {
        MemoryEvent event =
                requireEvent(tenantId, eventId, requesterSubjectType, requesterSubjectId);
        requireTransition(event, MemoryEventStatus.REVOKED,
                Set.of(MemoryEventStatus.CANDIDATE, MemoryEventStatus.ACTIVE,
                        MemoryEventStatus.REVOKED));
        transitionOrThrow(
                tenantId,
                eventId,
                Set.of(MemoryEventStatus.CANDIDATE, MemoryEventStatus.ACTIVE,
                        MemoryEventStatus.REVOKED),
                MemoryEventStatus.REVOKED);
        repository.deactivateEdgesForNode(tenantId, eventId);
        afterCommit(
                () -> {
                    try {
                        semanticIndex.delete(eventId);
                    } catch (RuntimeException ex) {
                        log.warn(
                                "memory semantic delete failed: tenantId={}, eventId={}, namespace={}",
                                tenantId,
                                eventId,
                                event.namespace(),
                                ex);
                    }
                });
    }

    /**
     * 校验事件存在且请求方经访问策略可读，供 Web 层在治理与关系查询前做校验。
     * 事件不存在与无权读取都抛 IllegalArgumentException，不区分以免被探活。
     *
     * @param tenantId 事件所属租户
     * @param eventId 事件标识
     * @param requesterSubjectType 请求方主体类型，可为 null（不限类型）
     * @param requesterSubjectId 请求方主体标识
     * @return 可访问的事件
     */
    public MemoryEvent requireAccessibleEvent(
            TenantId tenantId, String eventId, String requesterSubjectType, String requesterSubjectId) {
        return requireEvent(tenantId, eventId, requesterSubjectType, requesterSubjectId);
    }

    public List<MemoryEdge> relations(
            TenantId tenantId,
            String eventId,
            GraphType graphType,
            int limit,
            String requesterSubjectType,
            String requesterSubjectId) {
        requireEvent(tenantId, eventId, requesterSubjectType, requesterSubjectId);
        return repository.findEdges(
                tenantId, eventId, graphType, Math.min(Math.max(limit, 1), 200));
    }

    public MemoryRetrievalTrace trace(TenantId tenantId, String traceId) {
        return trace(tenantId, traceId, null, null);
    }

    /**
     * 按标识取检索追踪，并逐一校验追踪涉及的锚点与结果事件对请求方可读，
     * 任一不可读抛 MemoryAccessDeniedException；subjectType、subjectId 非空时还须
     * 与每个事件的主体一致。追踪不存在抛 IllegalArgumentException；
     * 追踪中已不存在的事件跳过校验。
     *
     * @param tenantId 追踪所属租户
     * @param traceId 追踪标识
     * @param subjectType 请求方主体类型；为 null 时不做主体一致性校验
     * @param subjectId 请求方主体标识；为 null 时不做主体一致性校验
     * @return 检索追踪记录
     */
    public MemoryRetrievalTrace trace(
            TenantId tenantId, String traceId, String subjectType, String subjectId) {
        MemoryRetrievalTrace trace =
                repository
                        .findRetrievalTrace(tenantId, traceId)
                        .orElseThrow(
                                () -> new IllegalArgumentException("retrieval trace not found"));
        java.util.stream.Stream.concat(
                        trace.anchorEventIds().stream(), trace.resultEventIds().stream())
                .distinct()
                .forEach(
                        id ->
                                repository
                                        .findEvent(tenantId, id)
                                        .ifPresent(
                                                event -> {
                                                    if (!accessPolicy.canRead(
                                                            new MemoryAccessRequest(
                                                                    tenantId,
                                                                    subjectType,
                                                                    subjectId,
                                                                    event.tenantId(),
                                                                    event.namespace(),
                                                                    event.subjectType(),
                                                                    event.subjectId(),
                                                                    event.sourceType(),
                                                                    event.sourceId()))) {
                                                        throw new MemoryAccessDeniedException();
                                                    }
                                                    if (subjectType != null
                                                            && subjectId != null
                                                            && (!subjectType.equalsIgnoreCase(
                                                                            event.subjectType())
                                                                    || !subjectId.equals(
                                                                            event.subjectId()))) {
                                                        throw new MemoryAccessDeniedException();
                                                    }
                                                }));
        return trace;
    }

    @Override
    public List<MemoryPath> retrieve(MemoryQuery query) {
        return retrieveWithTrace(query).paths();
    }

    public MemoryRetrievalResult retrieveWithTrace(MemoryQuery query) {
        TenantId tenantId = query.tenantId();
        List<MemoryPath> semantic = new ArrayList<>();
        try {
            semantic.addAll(semanticIndex.search(query, query.maxNodes()));
        } catch (MemorySemanticIndexUnavailableException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn(
                    "semantic recall failed; using durable anchors:"
                            + " tenantId={}, namespace={}, maxNodes={}",
                    tenantId,
                    query.namespace(),
                    query.maxNodes(),
                    ex);
        }
        Map<String, Double> rrf = new HashMap<>();
        Map<String, MemoryEvent> events = new HashMap<>();
        List<String> filtered = new ArrayList<>();
        int rank = 1;
        for (MemoryPath path : semantic) {
            if (!matches(query, path.event())) {
                filtered.add(path.event().id());
                continue;
            }
            rrf.merge(path.event().id(), 1d / (60 + rank++), Double::sum);
            events.put(path.event().id(), path.event());
        }
        String[] terms = query.text().toLowerCase().split("\\s+");
        for (MemoryEvent event : repository.findByNamespace(tenantId, query.namespace(), 1000)) {
            if (!matches(query, event)) {
                filtered.add(event.id());
                continue;
            }
            long hits =
                    java.util.Arrays.stream(terms)
                            .filter(t -> event.content().toLowerCase().contains(t))
                            .count();
            if (hits > 0) {
                rrf.merge(event.id(), (double) hits / (60 + rank++), Double::sum);
                events.put(event.id(), event);
            }
        }
        List<MemoryPath> rankedAnchors =
                events.entrySet().stream()
                        .sorted(
                                Comparator.<Map.Entry<String, MemoryEvent>>comparingDouble(
                                                e -> rrf.getOrDefault(e.getKey(), 0d))
                                        .reversed())
                        .limit(query.maxNodes())
                        .map(
                                e ->
                                        new MemoryPath(
                                                e.getValue(),
                                                e.getValue() == null ? 0 : rrf.get(e.getKey()),
                                                List.of()))
                        .toList();
        List<MemoryPath> anchors =
                withinTokenBudget(rankedAnchors, query.maxNodes(), query.maxTokens());
        List<MemoryPath> result = beam(anchors, query);
        String traceId = UUID.randomUUID().toString();
        Map<GraphType, Double> weights =
                query.graphTypes().stream()
                        .collect(
                                java.util.stream.Collectors.toMap(
                                        graph -> graph,
                                        graph -> graphWeight(query.intent(), graph)));
        List<List<String>> relationPaths =
                result.stream()
                        .map(
                                path ->
                                        path.edges().stream()
                                                .map(
                                                        edge ->
                                                                edge.graphType().name()
                                                                        + ":"
                                                                        + edge.relationType().code()
                                                                        + ":"
                                                                        + edge.sourceNodeId()
                                                                        + "->"
                                                                        + edge.targetNodeId())
                                                .toList())
                        .toList();
        repository.recordRetrievalTrace(
                new MemoryRetrievalTrace(
                        traceId,
                        tenantId,
                        query.namespace(),
                        query.text(),
                        anchors.stream().map(path -> path.event().id()).toList(),
                        weights,
                        relationPaths,
                        filtered,
                        result.stream().map(path -> path.event().id()).toList(),
                        Instant.now()));
        return new MemoryRetrievalResult(result, traceId);
    }

    private List<MemoryPath> withinTokenBudget(
            List<MemoryPath> candidates, int maxNodes, int maxTokens) {
        List<MemoryPath> selected = new ArrayList<>();
        long usedTokens = 0;
        for (MemoryPath candidate : candidates) {
            if (selected.size() >= maxNodes) break;
            int candidateTokens = tokenCount(candidate.event().content());
            if (usedTokens + candidateTokens <= maxTokens) {
                selected.add(candidate);
                usedTokens += candidateTokens;
            }
        }
        return List.copyOf(selected);
    }

    private boolean matches(MemoryQuery query, MemoryEvent event) {
        if (event.status() != MemoryEventStatus.ACTIVE
                || !query.namespace().equals(event.namespace())) return false;
        if (query.subjectType() != null
                && !query.subjectType().isBlank()
                && !query.subjectType().equals(event.subjectType())) return false;
        if (query.subjectId() != null
                && !query.subjectId().isBlank()
                && !query.subjectId().equals(event.subjectId())) return false;
        if (!accessPolicy.canRead(
                new MemoryAccessRequest(
                        query.tenantId(),
                        query.subjectType(),
                        query.subjectId(),
                        event.tenantId(),
                        event.namespace(),
                        event.subjectType(),
                        event.subjectId(),
                        event.sourceType(),
                        event.sourceId()))) return false;
        return (query.from() == null || !event.occurredAt().isBefore(query.from()))
                && (query.to() == null || !event.occurredAt().isAfter(query.to()));
    }

    private List<MemoryPath> beam(List<MemoryPath> anchors, MemoryQuery query) {
        Map<String, MemoryPath> best = new HashMap<>();
        List<MemoryPath> frontier = new ArrayList<>(anchors);
        for (MemoryPath path : frontier) best.put(path.event().id(), path);
        int tokenBudget = query.maxTokens();
        long[] usedTokens = {
            anchors.stream().mapToLong(path -> tokenCount(path.event().content())).sum()
        };
        for (int depth = 0;
                depth < query.maxDepth() && !frontier.isEmpty() && best.size() < query.maxNodes();
                depth++) {
            List<MemoryPath> next = new ArrayList<>();
            for (MemoryPath path : frontier)
                for (GraphType graph : query.graphTypes())
                    for (MemoryEdge edge :
                            repository.findEdges(query.tenantId(), path.event().id(), graph, 20)) {
                        String nodeId =
                                edge.sourceNodeId().equals(path.event().id())
                                        ? edge.targetNodeId()
                                        : edge.sourceNodeId();
                        repository
                                .findEvent(query.tenantId(), nodeId)
                                .filter(e -> matches(query, e))
                                .ifPresent(
                                        event -> {
                                            if (!best.containsKey(event.id())) {
                                                int candidateTokens = tokenCount(event.content());
                                                if (usedTokens[0] + candidateTokens <= tokenBudget) {
                                                    double graphWeight =
                                                            graphWeight(query.intent(), graph);
                                                    MemoryPath candidate =
                                                            new MemoryPath(
                                                                    event,
                                                                    path.score()
                                                                            * graphWeight
                                                                            * Math.max(
                                                                                    0.1,
                                                                                    edge.weight())
                                                                            * 0.7,
                                                                    concat(path.edges(), edge));
                                                    best.put(event.id(), candidate);
                                                    next.add(candidate);
                                                    usedTokens[0] += candidateTokens;
                                                }
                                            }
                                        });
                    }
            next.sort(Comparator.comparingDouble(MemoryPath::score).reversed());
            frontier = next.stream().limit(Math.max(1, Math.min(20, query.maxNodes()))).toList();
        }
        return ranked(best, query.maxNodes());
    }

    private List<MemoryPath> ranked(Map<String, MemoryPath> paths, int maxNodes) {
        return paths.values().stream()
                .sorted(Comparator.comparingDouble(MemoryPath::score).reversed())
                .limit(maxNodes)
                .toList();
    }

    private double graphWeight(MemoryQueryIntent intent, GraphType graph) {
        if (intent == MemoryQueryIntent.HYBRID) return 1.0;
        if ((intent == MemoryQueryIntent.SEMANTIC && graph == GraphType.SEMANTIC)
                || (intent == MemoryQueryIntent.TEMPORAL && graph == GraphType.TEMPORAL)
                || (intent == MemoryQueryIntent.CAUSAL && graph == GraphType.CAUSAL)
                || (intent == MemoryQueryIntent.ENTITY && graph == GraphType.ENTITY)) return 1.35;
        return 0.85;
    }

    private int tokenCount(String text) {
        return Math.max(1, TokenEstimator.estimateTokens(text));
    }

    private List<MemoryEdge> concat(List<MemoryEdge> current, MemoryEdge next) {
        List<MemoryEdge> result = new ArrayList<>(current);
        result.add(next);
        return result;
    }

    /**
     * 与 {@link #ingest} 同一个事务边界：supersede 经自调用 ingest，
     * 代理拦截不到内层调用，自身也需要事务，否则状态更新、边停用与
     * 新事件入库会在不同事务里提交。
     */
    @Override
    @Transactional
    public MemoryEvent supersede(
            TenantId tenantId,
            String oldEventId,
            IngestMemoryCommand replacement,
            String requesterSubjectType,
            String requesterSubjectId) {
        MemoryEvent oldEvent =
                requireEvent(tenantId, oldEventId, requesterSubjectType, requesterSubjectId);
        // 终态守卫 + CAS 必须在 ingest 之前：并发 revoke 先成功时本次整体回滚，
        // 不留已入库的替代事件；REVOKED/SUPERSEDED 不可再被取代。
        requireTransition(oldEvent, MemoryEventStatus.SUPERSEDED,
                Set.of(MemoryEventStatus.CANDIDATE, MemoryEventStatus.ACTIVE));
        transitionOrThrow(
                tenantId,
                oldEventId,
                Set.of(MemoryEventStatus.CANDIDATE, MemoryEventStatus.ACTIVE),
                MemoryEventStatus.SUPERSEDED);
        repository.deactivateEdgesForNode(tenantId, oldEventId);
        MemoryEvent next = ingest(replacement);
        afterCommit(
                () -> {
                    try {
                        semanticIndex.delete(oldEventId);
                    } catch (RuntimeException ex) {
                        log.warn(
                                "memory semantic delete on supersede failed:"
                                        + " tenantId={}, oldEventId={}, namespace={}",
                                tenantId,
                                oldEventId,
                                replacement.namespace(),
                                ex);
                    }
                });
        return next;
    }

    /**
     * 状态机前置守卫：当前状态不在允许集合内时抛 IllegalStateException，
     * 给出明确的非法转移原因；并发下状态被他人改走的情形由 CAS 兜底。
     */
    private static void requireTransition(
            MemoryEvent event, MemoryEventStatus target, Set<MemoryEventStatus> allowedFrom) {
        if (!allowedFrom.contains(event.status())) {
            throw new IllegalStateException(
                    "memory event in terminal or incompatible status "
                            + event.status()
                            + " cannot transition to "
                            + target
                            + ": eventId="
                            + event.id());
        }
    }

    /** 执行 CAS 状态转移，失败说明并发转移已先行完成，抛错回滚本次事务。 */
    private void transitionOrThrow(
            TenantId tenantId,
            String eventId,
            Set<MemoryEventStatus> allowedFrom,
            MemoryEventStatus target) {
        if (!repository.transitionEventStatus(tenantId, eventId, allowedFrom, target)) {
            throw new IllegalStateException(
                    "memory event status changed concurrently, cannot transition to "
                            + target
                            + ": eventId="
                            + eventId);
        }
    }

    /**
     * 语义索引等外部副作用延到事务提交后执行，回滚不留幻影索引；
     * 无活动事务时（降级）立即执行。
     */
    private static void afterCommit(Runnable action) {
        TransactionHookExecutor.register(
                new TransactionHook() {
                    @Override
                    public void afterCommit() {
                        action.run();
                    }
                },
                true);
    }

    private MemoryEvent requireEvent(
            TenantId tenantId, String eventId, String requesterSubjectType, String requesterSubjectId) {
        MemoryEvent event =
                repository
                        .findEvent(tenantId, eventId)
                        .orElseThrow(() -> new IllegalArgumentException("memory event not found"));
        if (!accessPolicy.canRead(
                new MemoryAccessRequest(
                        tenantId,
                        requesterSubjectType,
                        requesterSubjectId,
                        event.tenantId(),
                        event.namespace(),
                        event.subjectType(),
                        event.subjectId(),
                        event.sourceType(),
                        event.sourceId()))) {
            throw new IllegalArgumentException("memory access denied");
        }
        return event;
    }

    /**
     * 请求方无权查看某条检索追踪涉及的事件时抛出。消息固定为
     * memory access denied，不暴露事件细节。
     */
    private static final class MemoryAccessDeniedException extends IllegalArgumentException {
        /**
         * 序列化版本标识，用于保持异常对象的序列化兼容性。
         */
        private static final long serialVersionUID = 1L;

        private MemoryAccessDeniedException() {
            super("memory access denied");
        }
    }
}
