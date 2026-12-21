package com.shiyu.ai.agent.implementation.persistence.runtime;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;

import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * AI 运行及其事件流的 JDBC 仓储（@Primary 实现）。运行按租户与属主隔离，状态更新走 VERSION
 * 乐观锁；事件以 LAST_EVENT_SEQ 分配连续序号，出现终态事件后拒绝再追加，相同终态的重复
 * 追加幂等返回原序号。
 */
@Repository
@Primary
public class JdbcAiRuntimeRepository implements AiRunRepository {
    /**
     * 访问 AI_RUN、AI_RUN_EVENT 表的 JdbcTemplate。
     */
    private final JdbcTemplate jdbc;

    /**
     * 注入访问运行与事件表的 JdbcTemplate。
     *
     * @param jdbc 访问 AI_RUN、AI_RUN_EVENT 表的 JdbcTemplate
     */
    public JdbcAiRuntimeRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 将新运行写入 AI_RUN 一行，LAST_EVENT_SEQ 固定写 0；completedAt 为空时写 NULL。
     *
     * @param r 待插入的运行快照，其 tenantId 决定 TENANT_ID、ownerUserId 决定 OWNER_USER_ID
     */
    @Override
    public void insert(AiRun r) {
        long tenantValue = tenant(r.tenantId());
        jdbc.update(
                "INSERT INTO AI_RUN"
                    + " (ID,TENANT_ID,OWNER_USER_ID,APP_ID,APP_VERSION_ID,SOURCE_TYPE,SOURCE_ID,PARENT_RUN_ID,TRACE_ID,CONVERSATION_ID,GENERATION_ID,EXECUTION_ID,MODEL,PROMPT_HASH,STATUS,PROMPT_TOKENS,COMPLETION_TOKENS,ESTIMATED_USAGE,COST_SNAPSHOT,CREATED_AT,COMPLETED_AT,ERROR_CODE,LAST_EVENT_SEQ,VERSION)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                r.id(),
                tenantValue,
                r.ownerUserId().value(),
                r.appId(),
                r.appVersionId(),
                r.sourceType().name(),
                r.sourceId(),
                r.parentRunId(),
                r.traceId(),
                r.conversationId(),
                r.generationId(),
                r.executionId(),
                r.model(),
                r.promptHash(),
                r.status().name(),
                r.promptTokens(),
                r.completionTokens(),
                r.estimatedUsage(),
                r.costSnapshot(),
                Timestamp.from(r.createdAt()),
                r.completedAt() == null ? null : Timestamp.from(r.completedAt()),
                r.errorCode(),
                0L,
                r.version());
    }

    /**
     * 按运行 id、租户与属主查单个运行。
     *
     * @param id 运行 id
     * @param tenant 租户，须与当前 TenantScope 一致
     * @param owner 属主用户 id
     * @return 命中的运行；不存在或不属于该属主时为 empty
     */
    @Override
    public Optional<AiRun> find(String id, TenantId tenant, long owner) {
        return jdbc.query(
                "SELECT * FROM AI_RUN WHERE ID=? AND TENANT_ID=? AND OWNER_USER_ID=?",
                rs -> rs.next() ? Optional.of(mapRun(rs)) : Optional.empty(),
                id,
                tenant(tenant),
                owner);
    }

    /**
     * 列出某属主的运行，按创建时间倒序、id 升序。
     *
     * @param tenant 租户，须与当前 TenantScope 一致
     * @param owner 属主用户 id
     * @param limit 期望条数，钳制到 1..500
     * @return 运行列表，无匹配时为空列表
     */
    @Override
    public List<AiRun> list(TenantId tenant, long owner, int limit) {
        return jdbc.query(
                "SELECT * FROM AI_RUN WHERE TENANT_ID=? AND OWNER_USER_ID=? ORDER BY CREATED_AT"
                        + " DESC,ID ASC LIMIT ?",
                (rs, rowNum) -> mapRun(rs),
                tenant(tenant),
                owner,
                Math.max(1, Math.min(limit, 500)));
    }

    /**
     * 按 generationId、租户与属主查运行，多条命中时取创建时间最新的一条。
     *
     * @param generationId 关联的生成任务 id
     * @param tenant 租户，须与当前 TenantScope 一致
     * @param owner 属主用户 id
     * @return 命中的运行；无匹配时为 empty
     */
    @Override
    public Optional<AiRun> findByGeneration(String generationId, TenantId tenant, long owner) {
        return jdbc.query(
                "SELECT * FROM AI_RUN WHERE GENERATION_ID=? AND TENANT_ID=? AND OWNER_USER_ID=?"
                        + " ORDER BY CREATED_AT DESC,ID ASC LIMIT 1",
                rs -> rs.next() ? Optional.of(mapRun(rs)) : Optional.empty(),
                generationId,
                tenant(tenant),
                owner);
    }

    /**
     * 把 generation 绑定到运行，仅当 GENERATION_ID 尚为空时生效，已绑定不覆盖。
     *
     * @param runId 运行 id
     * @param tenant 租户，须与当前 TenantScope 一致
     * @param owner 属主用户 id
     * @param generationId 待绑定的生成任务 id
     * @return 1 表示已绑定；0 表示运行不存在、不属于该属主或已绑定
     */
    @Override
    public int linkGeneration(String runId, TenantId tenant, long owner, String generationId) {
        return jdbc.update(
                "UPDATE AI_RUN SET GENERATION_ID=? WHERE ID=? AND TENANT_ID=? AND OWNER_USER_ID=?"
                        + " AND GENERATION_ID IS NULL",
                generationId,
                runId,
                tenant(tenant),
                owner);
    }

    /**
     * 按 executionId、租户与属主查运行，多条命中时取创建时间最新的一条。
     *
     * @param executionId 关联的图执行 id
     * @param tenant 租户，须与当前 TenantScope 一致
     * @param owner 属主用户 id
     * @return 命中的运行；无匹配时为 empty
     */
    @Override
    public Optional<AiRun> findByExecution(String executionId, TenantId tenant, long owner) {
        return jdbc.query(
                "SELECT * FROM AI_RUN WHERE EXECUTION_ID=? AND TENANT_ID=? AND OWNER_USER_ID=?"
                        + " ORDER BY CREATED_AT DESC,ID ASC LIMIT 1",
                rs -> rs.next() ? Optional.of(mapRun(rs)) : Optional.empty(),
                executionId,
                tenant(tenant),
                owner);
    }

    /**
     * 乐观锁更新运行的状态、prompt/completion token 数、用量估算标记、成本快照、完成时间与
     * 错误码，并把 VERSION 写为 r.version()；仅当库中 VERSION 等于 expected 且租户、属主匹配时生效。
     *
     * @param r 含新状态与新版本号的运行快照
     * @param expected 更新前应匹配的库中版本号
     * @return 1 表示已更新；0 表示版本冲突或运行不存在
     */
    @Override
    public int update(AiRun r, long expected) {
        long tenantValue = tenant(r.tenantId());
        return jdbc.update(
                "UPDATE AI_RUN SET"
                    + " STATUS=?,PROMPT_TOKENS=?,COMPLETION_TOKENS=?,ESTIMATED_USAGE=?,COST_SNAPSHOT=?,COMPLETED_AT=?,ERROR_CODE=?,VERSION=?"
                    + " WHERE ID=? AND TENANT_ID=? AND OWNER_USER_ID=? AND VERSION=?",
                r.status().name(),
                r.promptTokens(),
                r.completionTokens(),
                r.estimatedUsage(),
                r.costSnapshot(),
                r.completedAt() == null ? null : Timestamp.from(r.completedAt()),
                r.errorCode(),
                r.version(),
                r.id(),
                tenantValue,
                r.ownerUserId().value(),
                expected);
    }

    /**
     * 在事务内先以乐观锁更新运行终态，再追加终态事件；更新行数不为 1 时抛
     * IllegalStateException 并回滚。payload 为空时按 {} 写入。
     *
     * @param run 含目标终态与新版本号的运行快照
     * @param expectedVersion 更新前应匹配的库中版本号
     * @param eventType 追加的终态事件类型
     * @param payload 事件序列化内容，为空时按 {} 处理
     * @param redacted 事件内容是否已脱敏
     * @return 携带最新 lastEventSeq 的运行快照
     */
    @Override
    @Transactional
    public AiRun updateTerminalAndAppend(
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

    @Override
    @Transactional
    public AiRun finishGenerationRun(
            String id,
            TenantId tenantId,
            long ownerUserId,
            AiRunStatus terminal,
            String errorCode,
            List<AiRunEventType> precedingEvents,
            String turnId,
            String stepId) {
        return AiRunRepository.super.finishGenerationRun(
                id, tenantId, ownerUserId, terminal, errorCode, precedingEvents, turnId, stepId);
    }

    @Override
    @Transactional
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
        return AiRunRepository.super.finishGenerationRun(
                id, tenantId, ownerUserId, terminal, errorCode, precedingEvents, turnId, stepId,
                errorDetail);
    }

    /**
     * 不带轮次、步骤与供应商请求关联地追加下一事件，委托十参重载完成序号分配与终态校验。
     *
     * @param runId 运行 id
     * @param tenantId 租户，须与当前 TenantScope 一致
     * @param ownerUserId 属主用户 id
     * @param type 事件类型
     * @param payload 事件序列化内容，为空时按 {} 处理
     * @param redacted 事件内容是否已脱敏
     * @param createdAt 事件时间，为空时用当前时间
     * @return 分配的事件序号；已终态且为相同终态重复追加时返回原终态序号
     */
    @Override
    @Transactional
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
     * 锁定运行行（FOR UPDATE）后以 LAST_EVENT_SEQ+1 分配序号追加事件，并同步推进 LAST_EVENT_SEQ；
     * 事件的会话、generation、execution、应用与 trace 字段从运行行复制，父序号为 seq-1（首事件为空）。
     * 已有终态事件时：相同终态、相同 payload 与相同脱敏标记视为幂等，校正 LAST_EVENT_SEQ 后返回
     * 原序号，其余情况抛 IllegalStateException；运行不存在抛 IllegalArgumentException。
     *
     * @param runId 运行 id
     * @param tenantId 租户，须与当前 TenantScope 一致
     * @param ownerUserId 属主用户 id
     * @param type 事件类型
     * @param payload 事件序列化内容，为空时按 {} 处理
     * @param redacted 事件内容是否已脱敏
     * @param createdAt 事件时间，为空时用当前时间
     * @param turnId 所属对话轮次 id，可为空
     * @param stepId 所属步骤 id，可为空
     * @param providerRequestId 模型供应商请求 id，可为空
     * @return 分配的事件序号，幂等重复终态时为原终态序号
     */
    @Override
    @Transactional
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
        String normalizedPayload = payload == null ? "{}" : payload;
        Long current =
                jdbc.query(
                        "SELECT LAST_EVENT_SEQ FROM AI_RUN WHERE ID=? AND TENANT_ID=? AND"
                                + " OWNER_USER_ID=? FOR UPDATE",
                        rs -> rs.next() ? rs.getLong(1) : null,
                        runId,
                        tenant(tenantId),
                        ownerUserId);
        if (current == null) throw new IllegalArgumentException("run not found");
        List<AiRunEvent> terminalEvents =
                jdbc.query(
                        "SELECT * FROM AI_RUN_EVENT WHERE RUN_ID=? AND TENANT_ID=? AND TYPE IN"
                            + " ('RUN_COMPLETED','RUN_FAILED','RUN_CANCELLED') ORDER BY SEQ LIMIT"
                            + " 1",
                        this::mapEvent,
                        runId,
                        tenant(tenantId));
        if (!terminalEvents.isEmpty()) {
            AiRunEvent existing = terminalEvents.get(0);
            if (!terminal(type)) throw new IllegalStateException("run is already terminal");
            if (existing.type() != type
                    || !java.util.Objects.equals(existing.payload(), normalizedPayload)
                    || existing.redacted() != redacted) {
                throw new IllegalStateException("run already has a different terminal event");
            }
            if (current != existing.seq()
                    && jdbc.update(
                                    "UPDATE AI_RUN SET LAST_EVENT_SEQ=? WHERE ID=? AND TENANT_ID=? AND"
                                            + " OWNER_USER_ID=? AND LAST_EVENT_SEQ=?",
                                    existing.seq(),
                                    runId,
                                    tenant(tenantId),
                                    ownerUserId,
                                    current)
                            != 1) {
                throw new IllegalStateException("run event sequence was modified");
            }
            return existing.seq();
        }
        long seq = current + 1;
        int updated =
                jdbc.update(
                        "UPDATE AI_RUN SET LAST_EVENT_SEQ=? WHERE ID=? AND TENANT_ID=? AND"
                                + " OWNER_USER_ID=? AND LAST_EVENT_SEQ=?",
                        seq,
                        runId,
                        tenant(tenantId),
                        ownerUserId,
                        current);
        if (updated != 1) throw new IllegalStateException("run event sequence was modified");
        try {
            jdbc.update(
                    "INSERT INTO AI_RUN_EVENT"
                        + " (RUN_ID,TENANT_ID,SEQ,TYPE,SCHEMA_VERSION,TURN_ID,STEP_ID,PARENT_EVENT_SEQ,CONVERSATION_ID,GENERATION_ID,EXECUTION_ID,APP_ID,APP_VERSION_ID,PROVIDER_REQUEST_ID,TRACE_ID,PAYLOAD,REDACTED,CREATED_AT)"
                        + " SELECT ?,TENANT_ID,?, ?,1,?,?,CASE WHEN ? > 1 THEN ? - 1 ELSE NULL"
                        + " END,CONVERSATION_ID,GENERATION_ID,EXECUTION_ID,APP_ID,APP_VERSION_ID,?,TRACE_ID,?,?,?"
                        + " FROM AI_RUN WHERE ID=? AND TENANT_ID=?",
                    runId,
                    seq,
                    type.name(),
                    turnId,
                    stepId,
                    seq,
                    seq,
                    providerRequestId,
                    normalizedPayload,
                    redacted,
                    Timestamp.from(createdAt == null ? Instant.now() : createdAt),
                    runId,
                    tenant(tenantId));
        } catch (org.springframework.dao.DuplicateKeyException duplicate) {
            AiRunEvent existing =
                    jdbc.queryForObject(
                            "SELECT * FROM AI_RUN_EVENT WHERE RUN_ID=? AND TENANT_ID=? AND SEQ=?",
                            this::mapEvent,
                            runId,
                            tenant(tenantId),
                            seq);
            if (existing.type() != type
                    || !java.util.Objects.equals(existing.payload(), normalizedPayload)
                    || existing.redacted() != redacted)
                throw new IllegalStateException(
                        "event sequence already contains a different payload", duplicate);
        }
        return seq;
    }

    private boolean terminal(AiRunEventType type) {
        return type == AiRunEventType.RUN_COMPLETED
                || type == AiRunEventType.RUN_FAILED
                || type == AiRunEventType.RUN_CANCELLED;
    }

    /**
     * 按事件自带序号追加：seq 必须恰为现有最大序号+1 且等于 LAST_EVENT_SEQ+1，终态后拒绝追加；
     * 同 seq 已存在且类型、payload、脱敏标记一致时幂等返回该 seq，不一致抛 IllegalStateException。
     * 成功后推进 LAST_EVENT_SEQ；运行不存在抛 IllegalArgumentException。
     *
     * @param e 待追加事件，其 seq 为期望序号、tenantId 决定租户
     * @return 事件序号 e.seq()
     */
    @Override
    @Transactional
    public long appendEvent(AiRunEvent e) {
        long tenantValue = tenant(e.tenantId());
        Long runLast =
                jdbc.query(
                        "SELECT LAST_EVENT_SEQ FROM AI_RUN WHERE ID=? AND TENANT_ID=? FOR UPDATE",
                        rs -> rs.next() ? rs.getLong(1) : null,
                        e.runId(),
                        tenantValue);
        if (runLast == null) throw new IllegalArgumentException("run not found");
        Long max =
                jdbc.queryForObject(
                        "SELECT COALESCE(MAX(SEQ),0) FROM AI_RUN_EVENT WHERE RUN_ID=? AND"
                                + " TENANT_ID=?",
                        Long.class,
                        e.runId(),
                        tenantValue);
        List<AiRunEvent> existing =
                jdbc.query(
                        "SELECT * FROM AI_RUN_EVENT WHERE RUN_ID=? AND TENANT_ID=? AND SEQ=?",
                        this::mapEvent,
                        e.runId(),
                        tenantValue,
                        e.seq());
        if (!existing.isEmpty()) {
            AiRunEvent old = existing.get(0);
            if (old.type() != e.type()
                    || !java.util.Objects.equals(old.payload(), e.payload())
                    || old.redacted() != e.redacted()) {
                throw new IllegalStateException(
                        "event sequence already contains a different payload");
            }
            return e.seq();
        }
        if (max != null && e.seq() != max + 1)
            throw new IllegalStateException("run event sequence must be contiguous");
        if (runLast != null && e.seq() != runLast + 1)
            throw new IllegalStateException("run event sequence must follow AI_RUN.LAST_EVENT_SEQ");
        Integer terminalCount =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM AI_RUN_EVENT WHERE RUN_ID=? AND TENANT_ID=? AND TYPE"
                                + " IN ('RUN_COMPLETED','RUN_FAILED','RUN_CANCELLED')",
                        Integer.class,
                        e.runId(),
                        tenantValue);
        if (terminalCount != null && terminalCount > 0)
            throw new IllegalStateException("run is already terminal");
        jdbc.update(
                "INSERT INTO AI_RUN_EVENT"
                    + " (RUN_ID,TENANT_ID,SEQ,TYPE,SCHEMA_VERSION,TURN_ID,STEP_ID,PARENT_EVENT_SEQ,CONVERSATION_ID,GENERATION_ID,EXECUTION_ID,APP_ID,APP_VERSION_ID,PROVIDER_REQUEST_ID,TRACE_ID,PAYLOAD,REDACTED,CREATED_AT)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                e.runId(),
                tenantValue,
                e.seq(),
                e.type().name(),
                e.schemaVersion(),
                e.turnId(),
                e.stepId(),
                e.parentEventSeq(),
                e.conversationId(),
                e.generationId(),
                e.executionId(),
                e.appId(),
                e.appVersionId(),
                e.providerRequestId(),
                e.traceId(),
                e.payload(),
                e.redacted(),
                Timestamp.from(e.createdAt()));
        if (runLast != null) {
            if (jdbc.update(
                            "UPDATE AI_RUN SET LAST_EVENT_SEQ=? WHERE ID=? AND TENANT_ID=? AND"
                                    + " LAST_EVENT_SEQ=?",
                            e.seq(),
                            e.runId(),
                            tenantValue,
                            runLast)
                    != 1) {
                throw new IllegalStateException("run event sequence was modified");
            }
        }
        return e.seq();
    }

    /**
     * 先校验运行存在且属于该租户与属主（否则抛 IllegalArgumentException），再按 seq 升序返回
     * seq 大于 after 的事件。
     *
     * @param id 运行 id
     * @param tenant 租户
     * @param owner 属主用户 id
     * @param after 起始序号（不含），断点续读时传已收到的最大 seq
     * @param limit 期望条数，钳制到 1..100000
     * @return 事件列表，无匹配时为空列表
     */
    @Override
    public List<AiRunEvent> events(String id, TenantId tenant, long owner, long after, int limit) {
        find(id, tenant, owner).orElseThrow(() -> new IllegalArgumentException("run not found"));
        return jdbc.query(
                "SELECT * FROM AI_RUN_EVENT WHERE RUN_ID=? AND TENANT_ID=? AND SEQ>? ORDER BY SEQ"
                        + " LIMIT ?",
                this::mapEvent,
                id,
                tenant.value(),
                after,
                Math.max(1, Math.min(limit, 100_000)));
    }

    private AiRunEvent mapEvent(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new AiRunEvent(
                rs.getString("RUN_ID"),
                new TenantId(rs.getLong("TENANT_ID")),
                rs.getLong("SEQ"),
                AiRunEventType.valueOf(rs.getString("TYPE")),
                rs.getInt("SCHEMA_VERSION"),
                rs.getString("TURN_ID"),
                rs.getString("STEP_ID"),
                (Long) rs.getObject("PARENT_EVENT_SEQ"),
                rs.getString("CONVERSATION_ID"),
                rs.getString("GENERATION_ID"),
                rs.getString("EXECUTION_ID"),
                rs.getString("APP_ID"),
                rs.getString("APP_VERSION_ID"),
                rs.getString("PROVIDER_REQUEST_ID"),
                rs.getString("TRACE_ID"),
                rs.getString("PAYLOAD"),
                rs.getBoolean("REDACTED"),
                rs.getTimestamp("CREATED_AT").toInstant());
    }

    private AiRun mapRun(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new AiRun(
                rs.getString("ID"),
                new TenantId(rs.getLong("TENANT_ID")),
                new UserId(rs.getLong("OWNER_USER_ID")),
                rs.getString("APP_ID"),
                rs.getString("APP_VERSION_ID"),
                AiRunSource.valueOf(rs.getString("SOURCE_TYPE")),
                rs.getString("SOURCE_ID"),
                rs.getString("PARENT_RUN_ID"),
                rs.getString("TRACE_ID"),
                rs.getString("CONVERSATION_ID"),
                rs.getString("GENERATION_ID"),
                rs.getString("EXECUTION_ID"),
                rs.getString("MODEL"),
                rs.getString("PROMPT_HASH"),
                AiRunStatus.valueOf(rs.getString("STATUS")),
                rs.getLong("PROMPT_TOKENS"),
                rs.getLong("COMPLETION_TOKENS"),
                rs.getBoolean("ESTIMATED_USAGE"),
                rs.getString("COST_SNAPSHOT"),
                rs.getTimestamp("CREATED_AT").toInstant(),
                rs.getTimestamp("COMPLETED_AT") == null
                        ? null
                        : rs.getTimestamp("COMPLETED_AT").toInstant(),
                rs.getString("ERROR_CODE"),
                rs.getLong("VERSION"),
                rs.getLong("LAST_EVENT_SEQ"));
    }

    private static long tenant(TenantId tenantId) {
        if (tenantId == null) throw new IllegalArgumentException("tenantId is required");
        TenantScope.requireMatches(tenantId);
        return tenantId.value();
    }
}
