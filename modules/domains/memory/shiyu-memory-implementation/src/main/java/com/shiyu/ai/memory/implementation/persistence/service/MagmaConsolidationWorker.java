package com.shiyu.ai.memory.implementation.persistence.service;

import com.shiyu.ai.common.foundation.jdbc.JdbcDialect;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.memory.contract.model.*;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import lombok.extern.slf4j.Slf4j;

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
 * 记忆整理后台 worker：定时领取 MEMORY_CONSOLIDATION_JOB 中的待处理任务，
 * 为新事件补建实体节点与 ENTITY、SEMANTIC、CAUSAL 边。任务带 60 秒租约防
 * 多实例重复领取；失败按尝试次数退避重试，尝试达 5 次置 FAILED。
 */
@Slf4j
@Component
public class MagmaConsolidationWorker {
    /**
     * 落库失败文案前缀，后附阶段、根因类型与脱敏截断消息（见 {@link #failureMessage}）。
     * LAST_ERROR 列宽 2000 且不对外透出，总长仍控制在 1000 内。
     */
    private static final String CONSOLIDATION_FAILURE_MESSAGE = "记忆整理失败，请稍后重试";
    /**
     * 基于 agentDataSource 的 JdbcTemplate。
     */
    private final JdbcTemplate jdbc;
    /**
     * 启动时探测的数据库方言，用于生成 upsert 与重试时间表达式。
     */
    private final JdbcDialect dialect;

    /**
     * 注入 agent 数据源并探测数据库方言。
     *
     * @param dataSource agent 数据源（agentDataSource）
     */
    public MagmaConsolidationWorker(@Qualifier("agentDataSource") DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.dialect = JdbcDialect.detect(jdbc);
    }

    /**
     * 每轮取至多 10 条已到期且租约过期的 PENDING、RUNNING 任务，逐条以 60 秒
     * 租约抢占后在任务所属租户上下文中整理：成功置 COMPLETED，失败退避重试、
     * 尝试达 5 次置 FAILED。抢占失败（已被其他实例领走）直接跳过。调度间隔默认
     * 3000 毫秒，可用 shiyu.memory.consolidation-delay-ms 调整。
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
            Long tenantId = null;
            String eventId = null;
            Integer attempts = null;
            try {
                Map<String, Object> jobRow =
                        jdbc.queryForMap(
                                "SELECT TENANT_ID,EVENT_ID,ATTEMPTS FROM"
                                        + " MEMORY_CONSOLIDATION_JOB WHERE ID=?",
                                id);
                tenantId = ((Number) jobRow.get("TENANT_ID")).longValue();
                Object eventValue = jobRow.get("EVENT_ID");
                eventId = eventValue == null ? null : String.valueOf(eventValue);
                Object attemptsValue = jobRow.get("ATTEMPTS");
                attempts =
                        attemptsValue instanceof Number number ? number.intValue() : null;
                long jobTenantId = tenantId;
                String jobEventId = eventId;
                TenantScope.withTenant(
                        new TenantId(jobTenantId),
                        () -> {
                            consolidate(id, jobTenantId, jobEventId);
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
                log.error(
                        "Memory consolidation failed, tenantId={}, eventId={}, jobId={},"
                                + " attempts={}",
                        tenantId,
                        eventId,
                        id,
                        attempts,
                        failure);
                try {
                    jdbc.update(
                            "UPDATE MEMORY_CONSOLIDATION_JOB SET STATUS=CASE WHEN ATTEMPTS>=5 THEN"
                                    + " 'FAILED' ELSE 'PENDING' END,LEASED_UNTIL=NULL,AVAILABLE_AT="
                                    + dialect.retryTimestampExpression("ATTEMPTS")
                                    + ",LAST_ERROR=?,UPDATED_AT=CURRENT_TIMESTAMP WHERE ID=? AND"
                                    + " STATUS='RUNNING' AND LEASED_UNTIL=? AND"
                                    + " LEASED_UNTIL>=CURRENT_TIMESTAMP",
                            failureMessage(failure),
                            id,
                            leaseUntil);
                } catch (RuntimeException updateFailure) {
                    log.error(
                            "Unable to record memory consolidation failure, tenantId={},"
                                    + " eventId={}, jobId={}, attempts={}",
                            tenantId,
                            eventId,
                            id,
                            attempts,
                            updateFailure);
                }
            }
        }
    }

    /**
     * 拼装落库 LAST_ERROR：前缀 + [stage=CONSOLIDATE, error=根因类型: 脱敏截断消息]，
     * 总长不超过 1000 字符（列宽 2000）；路径与 URL 查询串抹除。
     *
     * @param failure 整理失败异常，取其根因
     * @return 落库失败文案
     */
    private static String failureMessage(Throwable failure) {
        Throwable root = failure;
        while (root != null && root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        StringBuilder message =
                new StringBuilder(CONSOLIDATION_FAILURE_MESSAGE)
                        .append(" [stage=CONSOLIDATE, error=");
        if (root == null) {
            message.append("unknown");
        } else {
            message.append(root.getClass().getSimpleName());
            String cause = root.getMessage();
            if (cause != null && !cause.isBlank()) {
                String cleaned =
                        cause.replaceAll("[\\p{Cntrl}]+", " ")
                                .replaceAll("(?i)(https?://[^\\s?#]+)\\?[^\\s]*", "$1?<redacted>")
                                .replaceAll("(?:[A-Za-z]:)?(?:/[^\\s/:]+){2,}", "<path>")
                                .trim();
                if (cleaned.length() > 500) cleaned = cleaned.substring(0, 500) + "...";
                message.append(": ").append(cleaned);
            }
        }
        message.append(']');
        return message.length() <= 1000 ? message.toString() : message.substring(0, 1000);
    }

    /**
     * 为单个任务的事件建图：事件已撤销或被取代则跳过。先 upsert 主体实体并连
     * ENTITY about 边；再与同命名空间最近 100 条未撤销事件算 Jaccard 相似度，
     * 不低于 0.20 时连 SEMANTIC similar 边；attributes 的 causedByEventId 指向
     * 导致本事件的原因事件，该事件存在时连一条从原因事件指向本事件的 CAUSAL
     * causes 边（旧键 causesEventId 仍兼容读取）。边已存在时不重复建。
     *
     * @param jobId 整理任务标识
     * @param tenant 任务所属租户
     * @param eventId 待整理事件标识
     */
    private void consolidate(long jobId, long tenant, String eventId) {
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
        Object raw = attributes == null ? null : attributes.get("causedByEventId");
        if (raw == null && attributes != null) raw = attributes.get("causesEventId");
        if (raw != null && !String.valueOf(raw).isBlank()) {
            String causeEventId = String.valueOf(raw);
            Integer exists =
                    jdbc.queryForObject(
                            "SELECT COUNT(*) FROM MEMORY_EVENT WHERE TENANT_ID=? AND ID=?",
                            Integer.class,
                            tenant,
                            causeEventId);
            if (exists != null && exists > 0)
                edgeIfAbsent(
                        tenant,
                                causeEventId,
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
