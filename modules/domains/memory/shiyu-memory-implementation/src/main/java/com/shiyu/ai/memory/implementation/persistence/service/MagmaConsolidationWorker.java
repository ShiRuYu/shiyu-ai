package com.shiyu.ai.memory.implementation.persistence.service;

import com.shiyu.ai.common.foundation.jdbc.JdbcDialect;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.memory.contract.model.*;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import tools.jackson.core.type.TypeReference;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.sql.DataSource;

/**
 * 负责 Magma Consolidation 相关数据的存储或后台处理。
 */
@Component
public class MagmaConsolidationWorker {
    /**
     * 消息，表示当前对象中的对应属性。
     */
    private static final String CONSOLIDATION_FAILURE_MESSAGE = "记忆整理失败，请稍后重试";
    /**
     * JDBC，表示当前对象中的对应属性。
     */
    private final JdbcTemplate jdbc;
    /**
     * dialect 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final JdbcDialect dialect;

    /**
     * 执行 Magma Consolidation 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param dataSource 用于完成本次业务处理的 dataSource 参数。
     */
    public MagmaConsolidationWorker(@Qualifier("agentDataSource") DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.dialect = JdbcDialect.detect(jdbc);
    }

    /**
     * {@code processBatch} 执行当前模块定义的业务流程。
     */
    @Scheduled(fixedDelayString = "${shiyu.memory.consolidation-delay-ms:3000}")
    public void processBatch() {
        List<Long> ids =
                jdbc.query(
                        "SELECT ID FROM MEMORY_CONSOLIDATION_JOB WHERE STATUS IN"
                            + " ('PENDING','RUNNING') AND AVAILABLE_AT<=CURRENT_TIMESTAMP AND"
                            + " (LEASED_UNTIL IS NULL OR LEASED_UNTIL<CURRENT_TIMESTAMP) ORDER BY"
                            + " ID LIMIT 10",
                        (r, n) -> r.getLong(1));
        for (Long id : ids) {
            Timestamp leaseUntil = Timestamp.from(Instant.now().plusSeconds(60));
            int claimed =
                    jdbc.update(
                            "UPDATE MEMORY_CONSOLIDATION_JOB SET"
                                + " STATUS='RUNNING',LEASED_UNTIL=?,UPDATED_AT=CURRENT_TIMESTAMP,ATTEMPTS=ATTEMPTS+1"
                                + " WHERE ID=? AND STATUS IN ('PENDING','RUNNING') AND"
                                + " (LEASED_UNTIL IS NULL OR LEASED_UNTIL<CURRENT_TIMESTAMP)",
                            leaseUntil,
                            id);
            if (claimed == 0) continue;
            try {
                Long tenantId =
                        jdbc.queryForObject(
                                "SELECT TENANT_ID FROM MEMORY_CONSOLIDATION_JOB WHERE ID=?",
                                Long.class,
                                id);
                TenantScope.withTenant(
                        new TenantId(tenantId),
                        () -> {
                            consolidate(id);
                            return null;
                        });
                jdbc.update(
                        "UPDATE MEMORY_CONSOLIDATION_JOB SET"
                            + " STATUS='COMPLETED',LEASED_UNTIL=NULL,UPDATED_AT=CURRENT_TIMESTAMP"
                            + " WHERE ID=? AND STATUS='RUNNING' AND LEASED_UNTIL=? AND"
                            + " LEASED_UNTIL>=CURRENT_TIMESTAMP",
                        id,
                        leaseUntil);
            } catch (RuntimeException failure) {
                jdbc.update(
                        "UPDATE MEMORY_CONSOLIDATION_JOB SET STATUS=CASE WHEN ATTEMPTS>=5 THEN"
                                + " 'FAILED' ELSE 'PENDING' END,LEASED_UNTIL=NULL,AVAILABLE_AT="
                                + dialect.retryTimestampExpression("ATTEMPTS")
                                + ",LAST_ERROR=?,UPDATED_AT=CURRENT_TIMESTAMP WHERE ID=? AND"
                                + " STATUS='RUNNING' AND LEASED_UNTIL=? AND"
                                + " LEASED_UNTIL>=CURRENT_TIMESTAMP",
                        CONSOLIDATION_FAILURE_MESSAGE,
                        id,
                        leaseUntil);
            }
        }
    }

    /**
     * 合并并固化记忆。
     *
     * @param jobId jobId 参数。
     */
    private void consolidate(long jobId) {
        Map<String, Object> job =
                jdbc.queryForMap(
                        "SELECT TENANT_ID,EVENT_ID FROM MEMORY_CONSOLIDATION_JOB WHERE ID=?",
                        jobId);
        long tenant = ((Number) job.get("TENANT_ID")).longValue();
        String eventId = String.valueOf(job.get("EVENT_ID"));
        Map<String, Object> event =
                jdbc.queryForMap(
                        "SELECT * FROM MEMORY_EVENT WHERE TENANT_ID=? AND ID=?", tenant, eventId);
        if ("REVOKED".equalsIgnoreCase(String.valueOf(event.get("STATUS")))
                || "SUPERSEDED".equalsIgnoreCase(String.valueOf(event.get("STATUS")))) {
            return;
        }
        String entityId =
                UUID.nameUUIDFromBytes(
                                (tenant
                                                + ":"
                                                + event.get("SUBJECT_TYPE")
                                                + ":"
                                                + event.get("SUBJECT_ID"))
                                        .getBytes())
                        .toString();
        String entityType = String.valueOf(event.get("SUBJECT_TYPE"));
        String externalRef = String.valueOf(event.get("SUBJECT_ID"));
        String displayName = String.valueOf(event.get("SUBJECT_ID"));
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
                        "?, ?, ?, ?, ?, ?, ?, TRUE",
                        List.of("TENANT_ID", "ENTITY_TYPE", "EXTERNAL_REF"),
                        List.of("ID", "DISPLAY_NAME", "NORMALIZED_NAME", "ATTRIBUTES", "ACTIVE")),
                entityId,
                tenant,
                entityType,
                externalRef,
                displayName,
                displayName.toLowerCase(),
                "{}");
        edgeIfAbsent(
                tenant, eventId, entityId, "ENTITY", MemoryRelationType.about, 1.0, 1.0, "RULE", eventId);

        String content = String.valueOf(event.get("CONTENT"));
        String namespace = String.valueOf(event.get("NAMESPACE"));
        jdbc.query(
                "SELECT ID,CONTENT FROM MEMORY_EVENT WHERE TENANT_ID=? AND NAMESPACE=? AND"
                    + " STATUS<>'REVOKED' AND ID<>? ORDER BY OCCURRED_AT DESC, ID ASC LIMIT 100",
                (rs, row) -> {
                    double similarity = jaccard(content, rs.getString("CONTENT"));
                    if (similarity >= 0.20d)
                        edgeIfAbsent(
                                tenant,
                                eventId,
                                rs.getString("ID"),
                                "SEMANTIC",
                                MemoryRelationType.similar,
                                similarity,
                                similarity,
                                "RULE",
                                eventId);
                    return null;
                },
                tenant,
                namespace,
                eventId);

        Map<String, Object> attributes =
                JSONUtils.parseObject(
                        (String) event.get("ATTRIBUTES"),
                        new TypeReference<Map<String, Object>>() {});
        Object raw = attributes == null ? null : attributes.get("causesEventId");
        if (raw != null && !String.valueOf(raw).isBlank()) {
            String caused = String.valueOf(raw);
            Integer exists =
                    jdbc.queryForObject(
                            "SELECT COUNT(*) FROM MEMORY_EVENT WHERE TENANT_ID=? AND ID=?",
                            Integer.class,
                            tenant,
                            caused);
            if (exists != null && exists > 0)
                edgeIfAbsent(
                        tenant,
                                caused,
                                eventId,
                                "CAUSAL",
                                MemoryRelationType.causes,
                                1.0,
                                0.8,
                                "DOMAIN",
                                eventId);
        }
    }

    private void edgeIfAbsent(
            long tenant,
            String source,
            String target,
            String graph,
            MemoryRelationType relation,
            double weight,
            double confidence,
            String origin,
            String evidence) {
        Integer exists =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM MEMORY_EDGE WHERE TENANT_ID=? AND SOURCE_NODE_ID=?"
                                + " AND TARGET_NODE_ID=? AND GRAPH_TYPE=? AND RELATION_TYPE=? AND"
                                + " ACTIVE=TRUE",
                        Integer.class,
                        tenant,
                        source,
                        target,
                        graph,
                        relation.code());
        if (exists != null && exists > 0) return;
        String edgeId =
                UUID.nameUUIDFromBytes(
                                (tenant
                                                + ":"
                                                + source.length()
                                                + ":"
                                                + source
                                                + ":"
                                                + target.length()
                                                + ":"
                                                + target
                                                + ":"
                                                + graph.length()
                                                + ":"
                                                + graph
                                                + ":"
                                                + relation.code().length()
                                                + ":"
                                                + relation.code())
                                        .getBytes(StandardCharsets.UTF_8))
                        .toString();
        jdbc.update(
                dialect.upsert(
                        "MEMORY_EDGE",
                        List.of(
                                "ID",
                                "TENANT_ID",
                                "SOURCE_NODE_ID",
                                "TARGET_NODE_ID",
                                "GRAPH_TYPE",
                                "RELATION_TYPE",
                                "DIRECTED",
                                "WEIGHT",
                                "CONFIDENCE",
                                "ORIGIN",
                                "EVIDENCE_SOURCE",
                                "ACTIVE",
                                "CREATED_AT"),
                        "?, ?, ?, ?, ?, ?, TRUE, ?, ?, ?, ?, TRUE, CURRENT_TIMESTAMP",
                        List.of("ID"),
                        List.of("ACTIVE", "WEIGHT", "CONFIDENCE", "ORIGIN", "EVIDENCE_SOURCE")),
                edgeId,
                tenant,
                source,
                target,
                graph,
                relation.code(),
                weight,
                confidence,
                origin,
                evidence);
    }

    private static double jaccard(String left, String right) {
        Set<String> a = tokens(left), b = tokens(right);
        if (a.isEmpty() || b.isEmpty()) return 0d;
        Set<String> union = new HashSet<>(a);
        union.addAll(b);
        Set<String> intersection = new HashSet<>(a);
        intersection.retainAll(b);
        return (double) intersection.size() / union.size();
    }

    private static Set<String> tokens(String text) {
        Set<String> result = new HashSet<>();
        if (text == null) return result;
        for (String token : text.toLowerCase().split("[^\\p{L}\\p{Nd}]+")) {
            if (!token.isEmpty()) splitMixedToken(token, result);
        }
        return result;
    }

    /**
     * 混合 token 再按语种拆分：中文按字（单字 + 相邻二元词），拉丁/数字按词（长度至少 2）。
     *
     * <p>中文没有空格分隔，旧实现把整句当成一个 token，两句中文记忆的 Jaccard 相似度恒为 0，
     * SEMANTIC 边永远建不出来。汉字范围沿用 {@code ChineseChunkSplitter} 的约定。
     */
    private static void splitMixedToken(String token, Set<String> result) {
        StringBuilder run = new StringBuilder();
        boolean runIsCjk = false;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            boolean cjk = isCjk(c);
            if (!run.isEmpty() && cjk != runIsCjk) flushRun(run, runIsCjk, result);
            runIsCjk = cjk;
            run.append(c);
        }
        flushRun(run, runIsCjk, result);
    }

    private static void flushRun(StringBuilder run, boolean cjk, Set<String> result) {
        if (run.isEmpty()) return;
        if (cjk) {
            for (int i = 0; i < run.length(); i++) {
                result.add(String.valueOf(run.charAt(i)));
                if (i + 1 < run.length()) result.add(run.substring(i, i + 2));
            }
        } else if (run.length() >= 2) {
            result.add(run.toString());
        }
        run.setLength(0);
    }

    private static boolean isCjk(char c) {
        return c >= 0x4E00 && c <= 0x9FFF;
    }
}
