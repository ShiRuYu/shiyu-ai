package com.shiyu.ai.memory.implementation.persistence.repository;
import com.shiyu.ai.memory.implementation.domain.magma.model.MemoryEntity;
import com.shiyu.ai.memory.implementation.domain.magma.model.MemoryRetrievalTrace;
import com.shiyu.ai.memory.implementation.domain.magma.port.MagmaMemoryRepository;

import com.shiyu.ai.common.foundation.jdbc.JdbcDialect;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.memory.contract.model.*;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import tools.jackson.core.type.TypeReference;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import javax.sql.DataSource;

/**
 * MagmaMemoryRepository 的 JDBC 实现，基于 agentDataSource。每个方法先校验
 * 传入租户与当前租户上下文一致，SQL 全部带 TENANT_ID 条件；JSON 列
 * （attributes、追踪的集合字段）经 JSONUtils 序列化；upsert 等方言差异
 * 由 JdbcDialect 处理。
 */
@Component
public class JdbcMagmaMemoryRepository implements MagmaMemoryRepository {
    /**
     * 基于 agentDataSource 的 JdbcTemplate。
     */
    private final JdbcTemplate jdbc;
    /**
     * 启动时探测的数据库方言，用于生成 upsert 等方言 SQL。
     */
    private final JdbcDialect dialect;

    /**
     * 注入 agent 数据源并探测数据库方言。
     *
     * @param dataSource agent 数据源（agentDataSource）
     */
    public JdbcMagmaMemoryRepository(@Qualifier("agentDataSource") DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.dialect = JdbcDialect.detect(jdbc);
    }

    /**
     * 向 MEMORY_EVENT 插入一行，attributes 序列化为 JSON；标识重复时抛数据访问
     * 异常，不做冲突覆盖。
     *
     * @param e 待插入事件，其 tenantId 须与当前租户上下文一致
     */
    public void insertEvent(MemoryEvent e) {
        requireTenant(e.tenantId());
        jdbc.update(
                "INSERT INTO MEMORY_EVENT"
                    + " (ID,TENANT_ID,NAMESPACE,SUBJECT_TYPE,SUBJECT_ID,EVENT_TYPE,CONTENT,OCCURRED_AT,SOURCE_TYPE,SOURCE_ID,ATTRIBUTES,CONFIDENCE,IMPORTANCE,STATUS,CONFIRMATION_POLICY,CREATED_AT,UPDATED_AT)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                e.id(),
                e.tenantId().value(),
                e.namespace(),
                e.subjectType(),
                e.subjectId(),
                e.eventType(),
                e.content(),
                ts(e.occurredAt()),
                e.sourceType(),
                e.sourceId(),
                JSONUtils.toJsonString(e.attributes()),
                e.confidence(),
                e.importance(),
                e.status().name(),
                e.confirmationPolicy().name(),
                ts(e.createdAt()),
                ts(e.updatedAt()));
    }

    /**
     * 按 TENANT_ID 与 ID 查 MEMORY_EVENT 单行，不限状态。
     *
     * @param tenantId 事件所属租户
     * @param id 事件标识
     * @return 事件；不存在或不属于该租户时为空
     */
    public Optional<MemoryEvent> findEvent(TenantId tenantId, String id) {
        requireTenant(tenantId);
        return jdbc
                .query(
                        "SELECT * FROM MEMORY_EVENT WHERE TENANT_ID=? AND ID=?",
                        this::mapEvent,
                        tenantId.value(),
                        id)
                .stream()
                .findFirst();
    }

    /** 按有界批次读取租户事件，用于核对并恢复语义索引。 */
    public List<MemoryEvent> findEventsByIds(TenantId tenantId, List<String> ids) {
        requireTenant(tenantId);
        if (ids == null || ids.isEmpty()) return List.of();

        List<String> uniqueIds = ids.stream().filter(Objects::nonNull).distinct().toList();
        if (uniqueIds.isEmpty()) return List.of();

        List<MemoryEvent> events = new ArrayList<>(uniqueIds.size());
        for (int start = 0; start < uniqueIds.size(); start += 500) {
            List<String> batch = uniqueIds.subList(start, Math.min(start + 500, uniqueIds.size()));
            String placeholders = String.join(",", Collections.nCopies(batch.size(), "?"));
            Object[] parameters = new Object[batch.size() + 1];
            parameters[0] = tenantId.value();
            for (int i = 0; i < batch.size(); i++) parameters[i + 1] = batch.get(i);
            events.addAll(
                    jdbc.query(
                            "SELECT * FROM MEMORY_EVENT WHERE TENANT_ID=? AND ID IN ("
                                    + placeholders
                                    + ")",
                            this::mapEvent,
                            parameters));
        }
        return List.copyOf(events);
    }

    /**
     * 查同租户、同命名空间、同主体最新一条 ACTIVE 或 CANDIDATE 事件，
     * 按 OCCURRED_AT、CREATED_AT 倒序、ID 正序取第一条。
     *
     * @param tenantId 事件所属租户
     * @param ns 记忆命名空间
     * @param st 主体类型
     * @param sid 主体标识
     * @return 最新事件；无符合状态的事件时为空
     */
    public Optional<MemoryEvent> findLatestEvent(
            TenantId tenantId, String ns, String st, String sid) {
        requireTenant(tenantId);
        return jdbc
                .query(
                        "SELECT * FROM MEMORY_EVENT WHERE TENANT_ID=? AND NAMESPACE=? AND"
                            + " SUBJECT_TYPE=? AND SUBJECT_ID=? AND STATUS IN"
                            + " ('ACTIVE','CANDIDATE') ORDER BY OCCURRED_AT DESC, CREATED_AT DESC,"
                            + " ID ASC LIMIT 1",
                        this::mapEvent,
                        tenantId.value(),
                        ns,
                        st,
                        sid)
                .stream()
                .findFirst();
    }

    /**
     * 查 OCCURRED_AT 不晚于 occurredAt 的最近一条 ACTIVE 或 CANDIDATE 事件
     * （同租户、同命名空间、同主体），含与 occurredAt 相等者。
     *
     * @param tenantId 事件所属租户
     * @param ns 记忆命名空间
     * @param st 主体类型
     * @param sid 主体标识
     * @param occurredAt 时间上界（含）
     * @return 前驱事件；无则为空
     */
    @Override
    public Optional<MemoryEvent> findPreviousEvent(
            TenantId tenantId, String ns, String st, String sid, Instant occurredAt) {
        requireTenant(tenantId);
        return jdbc
                .query(
                        "SELECT * FROM MEMORY_EVENT WHERE TENANT_ID=? AND NAMESPACE=? AND"
                                + " SUBJECT_TYPE=? AND SUBJECT_ID=? AND STATUS IN"
                                + " ('ACTIVE','CANDIDATE') AND OCCURRED_AT<=? ORDER BY OCCURRED_AT"
                                + " DESC, CREATED_AT DESC, ID ASC LIMIT 1",
                        this::mapEvent,
                        tenantId.value(),
                        ns,
                        st,
                        sid,
                        ts(occurredAt))
                .stream()
                .findFirst();
    }

    /**
     * 查 OCCURRED_AT 严格晚于 occurredAt 的最早一条 ACTIVE 或 CANDIDATE 事件
     * （同租户、同命名空间、同主体）。
     *
     * @param tenantId 事件所属租户
     * @param ns 记忆命名空间
     * @param st 主体类型
     * @param sid 主体标识
     * @param occurredAt 时间下界（不含）
     * @return 后继事件；无则为空
     */
    @Override
    public Optional<MemoryEvent> findNextEvent(
            TenantId tenantId, String ns, String st, String sid, Instant occurredAt) {
        requireTenant(tenantId);
        return jdbc
                .query(
                        "SELECT * FROM MEMORY_EVENT WHERE TENANT_ID=? AND NAMESPACE=? AND"
                                + " SUBJECT_TYPE=? AND SUBJECT_ID=? AND STATUS IN"
                                + " ('ACTIVE','CANDIDATE') AND OCCURRED_AT>? ORDER BY OCCURRED_AT,"
                                + " CREATED_AT, ID ASC LIMIT 1",
                        this::mapEvent,
                        tenantId.value(),
                        ns,
                        st,
                        sid,
                        ts(occurredAt))
                .stream()
                .findFirst();
    }

    /**
     * 按 OCCURRED_AT 倒序、ID 正序取同主体最近的 ACTIVE 或 CANDIDATE 事件。
     *
     * @param tenantId 事件所属租户
     * @param ns 记忆命名空间
     * @param st 主体类型
     * @param sid 主体标识
     * @param limit 最多返回条数，归一化到 1~200
     * @return 事件列表，发生时间倒序；无则为空列表
     */
    public List<MemoryEvent> findCandidates(
            TenantId tenantId, String ns, String st, String sid, int limit) {
        requireTenant(tenantId);
        return jdbc.query(
                "SELECT * FROM MEMORY_EVENT WHERE TENANT_ID=? AND NAMESPACE=? AND SUBJECT_TYPE=?"
                    + " AND SUBJECT_ID=? AND STATUS IN ('ACTIVE','CANDIDATE') ORDER BY OCCURRED_AT"
                    + " DESC, ID ASC LIMIT ?",
                this::mapEvent,
                tenantId.value(),
                ns,
                st,
                sid,
                Math.min(Math.max(limit, 1), 200));
    }

    /**
     * 按 OCCURRED_AT、ID 正序扫描命名空间内 STATUS 不为 REVOKED 的事件，
     * 供关键词召回；CANDIDATE、SUPERSEDED 也在内，由调用方再过滤。
     *
     * @param tenantId 事件所属租户
     * @param ns 记忆命名空间
     * @param limit 最多返回条数，归一化到 1~100000
     * @return 事件列表，发生时间正序；无则为空列表
     */
    @Override
    public List<MemoryEvent> findByNamespace(TenantId tenantId, String ns, int limit) {
        requireTenant(tenantId);
        return jdbc.query(
                "SELECT * FROM MEMORY_EVENT WHERE TENANT_ID=? AND NAMESPACE=? AND STATUS<>'REVOKED'"
                        + " ORDER BY OCCURRED_AT, ID ASC LIMIT ?",
                this::mapEvent,
                tenantId.value(),
                ns,
                Math.min(Math.max(limit, 1), 100000));
    }

    /**
     * 读取命名空间内的全部事件，使语义索引重建也能替换已撤销事件的向量。
     *
     * @param tenantId 事件所属租户
     * @param ns 需要重建的命名空间
     * @param afterId 排他性的事件标识游标，为空时从首条事件开始
     * @param limit 最多读取的源事件数
     * @return 全部匹配事件，包括已撤销事件
     */
    public List<MemoryEvent> findEventsForSemanticIndexRebuild(
            TenantId tenantId, String ns, String afterId, int limit) {
        requireTenant(tenantId);
        return jdbc.query(
                "SELECT * FROM MEMORY_EVENT WHERE TENANT_ID=? AND NAMESPACE=? AND ID>?"
                        + " ORDER BY ID ASC LIMIT ?",
                this::mapEvent,
                tenantId.value(),
                ns,
                afterId == null ? "" : afterId,
                Math.max(limit, 1));
    }

    /**
     * 状态机 CAS：UPDATE 带 {@code AND STATUS IN (前置状态...)} 条件，
     * 当前状态不在前置集合内时影响 0 行并返回 false，终态不可复活，
     * 并发转移由行锁串行化后只有一个成功。
     *
     * @param tenantId 事件所属租户
     * @param id 事件标识
     * @param expectedStatuses 允许转移的前置状态集合，非空
     * @param newStatus 转移后的状态，存枚举名
     * @return 是否转移成功（影响行数为 1）
     */
    @Override
    public boolean transitionEventStatus(
            TenantId tenantId,
            String id,
            Collection<MemoryEventStatus> expectedStatuses,
            MemoryEventStatus newStatus) {
        requireTenant(tenantId);
        Objects.requireNonNull(newStatus, "newStatus must not be null");
        if (expectedStatuses == null || expectedStatuses.isEmpty()) {
            throw new IllegalArgumentException("expectedStatuses must not be empty");
        }
        String placeholders = String.join(",", Collections.nCopies(expectedStatuses.size(), "?"));
        List<Object> args = new ArrayList<>();
        args.add(newStatus.name());
        args.add(tenantId.value());
        args.add(id);
        expectedStatuses.forEach(status -> args.add(status.name()));
        int rows =
                jdbc.update(
                        "UPDATE MEMORY_EVENT SET STATUS=?,UPDATED_AT=CURRENT_TIMESTAMP"
                                + " WHERE TENANT_ID=? AND ID=? AND STATUS IN ("
                                + placeholders
                                + ")",
                        args.toArray());
        return rows == 1;
    }

    /**
     * 把 MEMORY_EDGE 中以该节点为源或目标的边全部置 ACTIVE=FALSE，不物理删除。
     *
     * @param tenantId 边所属租户
     * @param nodeId 节点标识（事件或实体标识）
     */
    @Override
    public void deactivateEdgesForNode(TenantId tenantId, String nodeId) {
        requireTenant(tenantId);
        jdbc.update(
                "UPDATE MEMORY_EDGE SET ACTIVE=FALSE WHERE TENANT_ID=? AND (SOURCE_NODE_ID=? OR"
                        + " TARGET_NODE_ID=?)",
                tenantId.value(),
                nodeId,
                nodeId);
    }

    /**
     * 向 MEMORY_ENTITY 插入或更新实体，冲突键为（TENANT_ID、ENTITY_TYPE、
     * EXTERNAL_REF），冲突时覆盖 ID、展示名、归一化名、属性与 ACTIVE；
     * upsert 语法按方言生成。
     *
     * @param e 待写入实体，attributes 序列化为 JSON
     */
    public void upsertEntity(MemoryEntity e) {
        requireTenant(e.tenantId());
        jdbc.update(
                dialect.upsert(
                        "MEMORY_ENTITY",
                        List.of(
                                "ID",
                                "TENANT_ID",
                                "ENTITY_TYPE",
                                "EXTERNAL_REF",
                                "DISPLAY_NAME",
                                "NORMALIZED_NAME",
                                "ATTRIBUTES",
                                "ACTIVE"),
                        "?, ?, ?, ?, ?, ?, ?, ?",
                        List.of("TENANT_ID", "ENTITY_TYPE", "EXTERNAL_REF"),
                        List.of("ID", "DISPLAY_NAME", "NORMALIZED_NAME", "ATTRIBUTES", "ACTIVE")),
                e.id(),
                e.tenantId().value(),
                e.entityType(),
                e.externalRef(),
                e.displayName(),
                e.normalizedName(),
                JSONUtils.toJsonString(e.attributes()),
                e.active());
    }

    /**
     * 向 MEMORY_EDGE 插入一行：图类型与来源存枚举名，关系类型存关系码。
     * 不查重，重复边由调用方先查避免。
     *
     * @param e 待插入的关系边
     */
    public void insertEdge(MemoryEdge e) {
        requireTenant(e.tenantId());
        jdbc.update(
                "INSERT INTO MEMORY_EDGE"
                    + " (ID,TENANT_ID,SOURCE_NODE_ID,TARGET_NODE_ID,GRAPH_TYPE,RELATION_TYPE,DIRECTED,WEIGHT,CONFIDENCE,ORIGIN,EVIDENCE_SOURCE,ACTIVE,CREATED_AT)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)",
                e.id(),
                e.tenantId().value(),
                e.sourceNodeId(),
                e.targetNodeId(),
                e.graphType().name(),
                e.relationType().code(),
                e.directed(),
                e.weight(),
                e.confidence(),
                e.origin().name(),
                e.evidenceSource(),
                e.active(),
                ts(e.createdAt()));
    }

    /**
     * 查 MEMORY_EDGE 中 ACTIVE=TRUE、图类型匹配且源或目标为该节点的边，
     * 按 CONFIDENCE 倒序、ID 正序返回。
     *
     * @param tenantId 边所属租户
     * @param nodeId 节点标识（事件或实体标识）
     * @param graphType 图类型（TEMPORAL、SEMANTIC、CAUSAL、ENTITY）
     * @param limit 最多返回边数，归一化到 1~200
     * @return 启用中的关系边；无则为空列表
     */
    public List<MemoryEdge> findEdges(
            TenantId tenantId, String nodeId, GraphType graphType, int limit) {
        requireTenant(tenantId);
        return jdbc.query(
                "SELECT * FROM MEMORY_EDGE WHERE TENANT_ID=? AND (SOURCE_NODE_ID=? OR"
                        + " TARGET_NODE_ID=?) AND GRAPH_TYPE=? AND ACTIVE=TRUE ORDER BY CONFIDENCE"
                        + " DESC, ID ASC LIMIT ?",
                this::mapEdge,
                tenantId.value(),
                nodeId,
                nodeId,
                graphType.name(),
                Math.min(Math.max(limit, 1), 200));
    }

    /**
     * 向 MEMORY_CONSOLIDATION_JOB 插入一条 PENDING 任务：尝试次数 0，
     * AVAILABLE_AT 为当前时间，立即可被 worker 领取。
     *
     * @param tenantId 事件所属租户
     * @param eventId 待整理事件标识
     */
    public void enqueueConsolidation(TenantId tenantId, String eventId) {
        requireTenant(tenantId);
        Instant now = Instant.now();
        jdbc.update(
                "INSERT INTO MEMORY_CONSOLIDATION_JOB"
                        + " (TENANT_ID,EVENT_ID,STATUS,ATTEMPTS,AVAILABLE_AT,CREATED_AT,UPDATED_AT)"
                        + " VALUES (?,?, 'PENDING',0,?,?,?)",
                tenantId.value(),
                eventId,
                ts(now),
                ts(now),
                ts(now));
    }

    /**
     * 向 MEMORY_RETRIEVAL_TRACE 插入一行：锚点、关系路径、被过滤与结果事件标识
     * 序列化为 JSON，图权重以图类型名为键序列化。
     *
     * @param trace 待记录的检索追踪
     */
    @Override
    public void recordRetrievalTrace(MemoryRetrievalTrace trace) {
        requireTenant(trace.tenantId());
        Map<String, Double> weights =
                trace.graphWeights().entrySet().stream()
                        .collect(
                                java.util.stream.Collectors.toMap(
                                        e -> e.getKey().name(), Map.Entry::getValue));
        jdbc.update(
                "INSERT INTO MEMORY_RETRIEVAL_TRACE"
                    + " (ID,TENANT_ID,NAMESPACE,QUERY_TEXT,ANCHOR_EVENT_IDS,GRAPH_WEIGHTS_JSON,RELATION_PATHS_JSON,FILTERED_EVENT_IDS,RESULT_EVENT_IDS,CREATED_AT)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?)",
                trace.id(),
                trace.tenantId().value(),
                trace.namespace(),
                trace.queryText(),
                JSONUtils.toJsonString(trace.anchorEventIds()),
                JSONUtils.toJsonString(weights),
                JSONUtils.toJsonString(trace.relationPaths()),
                JSONUtils.toJsonString(trace.filteredEventIds()),
                JSONUtils.toJsonString(trace.resultEventIds()),
                ts(trace.createdAt()));
    }

    /**
     * 按 TENANT_ID 与 ID 查 MEMORY_RETRIEVAL_TRACE 单行，反序列化 JSON 列
     * 重组追踪记录。
     *
     * @param tenantId 追踪所属租户
     * @param id 追踪标识
     * @return 追踪记录；不存在或不属于该租户时为空
     */
    @Override
    public Optional<MemoryRetrievalTrace> findRetrievalTrace(TenantId tenantId, String id) {
        requireTenant(tenantId);
        return jdbc
                .query(
                        "SELECT * FROM MEMORY_RETRIEVAL_TRACE WHERE TENANT_ID=? AND ID=?",
                        (r, n) -> {
                            List<String> anchors = parseList(r.getString("ANCHOR_EVENT_IDS"));
                            Map<String, Object> rawWeights =
                                    parseMap(r.getString("GRAPH_WEIGHTS_JSON"));
                            Map<GraphType, Double> weights =
                                    rawWeights.entrySet().stream()
                                            .collect(
                                                    java.util.stream.Collectors.toMap(
                                                            e -> GraphType.valueOf(e.getKey()),
                                                            e ->
                                                                    ((Number) e.getValue())
                                                                            .doubleValue()));
                            List<List<String>> paths =
                                    parsePaths(r.getString("RELATION_PATHS_JSON"));
                            return new MemoryRetrievalTrace(
                                    r.getString("ID"),
                                    new TenantId(r.getLong("TENANT_ID")),
                                    r.getString("NAMESPACE"),
                                    r.getString("QUERY_TEXT"),
                                    anchors,
                                    weights,
                                    paths,
                                    parseList(r.getString("FILTERED_EVENT_IDS")),
                                    parseList(r.getString("RESULT_EVENT_IDS")),
                                    r.getTimestamp("CREATED_AT").toInstant());
                        },
                        tenantId.value(),
                        id)
                .stream()
                .findFirst();
    }

    private MemoryEvent mapEvent(ResultSet r, int n) throws java.sql.SQLException {
        Map<String, Object> attrs = JSONUtils.parseMap(r.getString("ATTRIBUTES"));
        return new MemoryEvent(
                r.getString("ID"),
                new TenantId(r.getLong("TENANT_ID")),
                r.getString("NAMESPACE"),
                r.getString("SUBJECT_TYPE"),
                r.getString("SUBJECT_ID"),
                r.getString("EVENT_TYPE"),
                r.getString("CONTENT"),
                r.getTimestamp("OCCURRED_AT").toInstant(),
                r.getString("SOURCE_TYPE"),
                r.getString("SOURCE_ID"),
                attrs,
                r.getDouble("CONFIDENCE"),
                r.getDouble("IMPORTANCE"),
                MemoryEventStatus.valueOf(r.getString("STATUS")),
                ConfirmationPolicy.valueOf(r.getString("CONFIRMATION_POLICY")),
                r.getTimestamp("CREATED_AT").toInstant(),
                r.getTimestamp("UPDATED_AT").toInstant());
    }

    private MemoryEdge mapEdge(ResultSet r, int n) throws java.sql.SQLException {
        return new MemoryEdge(
                r.getString("ID"),
                new TenantId(r.getLong("TENANT_ID")),
                r.getString("SOURCE_NODE_ID"),
                r.getString("TARGET_NODE_ID"),
                GraphType.valueOf(r.getString("GRAPH_TYPE")),
                MemoryRelationType.fromCode(r.getString("RELATION_TYPE")),
                r.getBoolean("DIRECTED"),
                r.getDouble("WEIGHT"),
                r.getDouble("CONFIDENCE"),
                EdgeOrigin.valueOf(r.getString("ORIGIN")),
                r.getString("EVIDENCE_SOURCE"),
                r.getBoolean("ACTIVE"),
                r.getTimestamp("CREATED_AT").toInstant());
    }

    private List<String> parseList(String value) {
        return value == null || value.isBlank()
                ? List.of()
                : JSONUtils.parseObject(value, new TypeReference<List<String>>() {});
    }

    private Map<String, Object> parseMap(String value) {
        return value == null || value.isBlank()
                ? Map.of()
                : JSONUtils.parseObject(value, new TypeReference<Map<String, Object>>() {});
    }

    private List<List<String>> parsePaths(String value) {
        return value == null || value.isBlank()
                ? List.of()
                : JSONUtils.parseObject(value, new TypeReference<List<List<String>>>() {});
    }

    private static Timestamp ts(Instant i) {
        return Timestamp.from(i == null ? Instant.now() : i);
    }

    private static void requireTenant(TenantId tenantId) {
        TenantScope.requireMatches(tenantId);
    }
}
