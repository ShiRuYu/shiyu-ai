package com.shiyu.ai.conversation.implementation.infrastructure.persistence.repository;

import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.contract.runtime.AiRunEventType;
import com.shiyu.ai.agent.contract.runtime.AiRunRepository;
import com.shiyu.ai.agent.contract.runtime.AiRunStatus;
import com.shiyu.ai.common.foundation.tx.TransactionTemplateExecutor;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.GenerationEvent;
import com.shiyu.ai.conversation.implementation.domain.model.GenerationEventType;
import com.shiyu.ai.conversation.implementation.domain.model.RecoveredGeneration;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

/**
 * GenerationRepository 的 JDBC 实现（agentDataSource）：生成记录存 CHAT_GENERATION_RUN，
 * 未终结生成在 CHAT_GENERATION_ACTIVE 占位以保证同一输入消息至多一个活动生成；
 * 生成事件不单独建表，映射后写入关联 AI run 的事件流；另负责超时生成的扫描回收。
 */
@Slf4j
@Component
public class JdbcGenerationRepository implements GenerationRepository {
    /**
     * 基于 agent 数据源的 JDBC 访问入口。
     */
    private final JdbcTemplate jdbc;
    /**
     * AI run 仓储：生成事件追加与 runtime 终态收尾经此转发。
     */
    private final AiRunRepository runtimeRuns;
    /** 编程式事务执行器：超时回收逐条在各自租户事务内处理。 */
    private final TransactionTemplateExecutor transactions;

    public com.shiyu.ai.agent.contract.runtime.AiRun finishRuntimeTerminal(
            String runtimeRunId,
            TenantId tenantId,
            long ownerUserId,
            AiRunStatus status,
            String errorCode,
            List<AiRunEventType> precedingEvents,
            String turnId,
            String stepId) {
        if (runtimeRunId == null || runtimeRunId.isBlank()) return null;
        return runtimeRuns.finishGenerationRun(
                runtimeRunId, tenantId, ownerUserId, status, errorCode, precedingEvents, turnId, stepId);
    }

    /**
     * 容器装配：以 agent 数据源建 JdbcTemplate，超时回收的事务经 foundation
     * {@link TransactionTemplateExecutor} 执行（复用默认事务管理器，与本类
     * {@code @Transactional} 方法同一管理器，不再自建事务管理器）。
     *
     * @param dataSource agent 数据源
     * @param runtimeRuns AI run 仓储，用于事件追加与 runtime 收尾
     * @param transactions 编程式事务执行器
     */
    @Autowired
    public JdbcGenerationRepository(
            @Qualifier("agentDataSource") DataSource dataSource,
            AiRunRepository runtimeRuns,
            TransactionTemplateExecutor transactions) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.runtimeRuns = runtimeRuns;
        this.transactions = transactions;
    }

    /**
     * 非容器直构（测试等）：事务执行器按传入数据源经 foundation 工厂创建。
     *
     * @param dataSource 数据源
     * @param runtimeRuns AI run 仓储，用于事件追加与 runtime 收尾
     */
    public JdbcGenerationRepository(DataSource dataSource, AiRunRepository runtimeRuns) {
        this(dataSource, runtimeRuns, TransactionTemplateExecutor.forDataSource(dataSource));
    }

    /**
     * 事务内登记生成：先按会话反查租户并校验上下文，再写 CHAT_GENERATION_ACTIVE 占位
     * （唯一冲突转为 IllegalStateException，表示该输入消息已有活动生成），最后插入生成记录。
     *
     * @param g 待登记的生成运行
     */
    @Override
    @Transactional
    public void insert(GenerationRun g) {
        Long tenant =
                jdbc.queryForObject(
                        "SELECT TENANT_ID FROM CHAT_CONVERSATION WHERE ID=?",
                        Long.class,
                        g.conversationId());
        if (tenant == null) throw new IllegalArgumentException("conversation not found");
        TenantScope.requireMatches(new TenantId(tenant));
        try {
            jdbc.update(
                    "INSERT INTO CHAT_GENERATION_ACTIVE"
                        + " (TENANT_ID,CONVERSATION_ID,INPUT_MESSAGE_ID,GENERATION_ID,CREATED_AT)"
                        + " VALUES (?,?,?,?,?)",
                    tenant,
                    g.conversationId(),
                    g.inputMessageId(),
                    g.id(),
                    ts(g.createdAt()));
        } catch (org.springframework.dao.DuplicateKeyException ex) {
            throw new IllegalStateException("a generation is already running for this message", ex);
        }
        jdbc.update(
                "INSERT INTO CHAT_GENERATION_RUN"
                    + " (ID,TENANT_ID,CONVERSATION_ID,INPUT_MESSAGE_ID,ASSISTANT_MESSAGE_ID,RUNTIME_RUN_ID,SPEAKER_ID,PLATFORM,MODEL,STATUS,PROMPT_TOKENS,COMPLETION_TOKENS,LATENCY_MS,ERROR_CODE,LAST_EVENT_SEQUENCE,CANCEL_REQUESTED,VERSION,CREATED_AT,UPDATED_AT)"
                    + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                g.id(),
                tenant,
                g.conversationId(),
                g.inputMessageId(),
                g.assistantMessageId(),
                g.runtimeRunId(),
                g.speakerId(),
                g.platform(),
                g.model(),
                g.status().name(),
                g.promptTokens(),
                g.completionTokens(),
                g.latencyMs(),
                g.errorCode(),
                g.lastEventSequence(),
                g.cancelRequested(),
                g.version(),
                ts(g.createdAt()),
                ts(g.updatedAt()));
    }

    /**
     * 删除当前租户中仍处于 CREATED 状态的生成，并清理其活动生成占位。
     *
     * @param id 待回滚创建的生成标识
     * @param tenantId 生成记录所属租户，必须与当前租户上下文一致
     * @param ownerUserId 发起创建回滚的用户标识
     * @return 删除的生成记录数，状态已变化或记录不存在时为 0
     */
    @Override
    @Transactional
    public int deleteCreated(String id, TenantId tenantId, long ownerUserId) {
        TenantScope.requireMatches(tenantId);
        int deleted =
                jdbc.update(
                        // 属主校验经所属会话；会话已被删除的孤儿生成仍可回滚清理，
                        // 他人现存会话下的生成不删。
                        "DELETE FROM CHAT_GENERATION_RUN WHERE ID=? AND TENANT_ID=? AND"
                                + " STATUS='CREATED' AND (CONVERSATION_ID IN (SELECT ID FROM"
                                + " CHAT_CONVERSATION WHERE OWNER_USER_ID=?) OR CONVERSATION_ID"
                                + " NOT IN (SELECT ID FROM CHAT_CONVERSATION))",
                        id,
                        tenantId.value(),
                        ownerUserId);
        if (deleted == 1) {
            jdbc.update(
                    "DELETE FROM CHAT_GENERATION_ACTIVE WHERE GENERATION_ID=? AND TENANT_ID=?",
                    id,
                    tenantId.value());
        }
        return deleted;
    }

    @Override
    public Optional<GenerationRun> find(String id, TenantId tenantId, long ownerUserId) {
        TenantScope.requireMatches(tenantId);
        return jdbc
                .query(
                        "SELECT g.* FROM CHAT_GENERATION_RUN g JOIN CHAT_CONVERSATION c ON"
                                + " c.ID=g.CONVERSATION_ID WHERE g.ID=? AND g.TENANT_ID=? AND"
                                + " c.OWNER_USER_ID=?",
                        this::map,
                        id,
                        tenantId.value(),
                        ownerUserId)
                .stream()
                .findFirst();
    }

    /**
     * 查 CHAT_GENERATION_ACTIVE 中该会话 + 输入消息 + 租户的活动占位是否存在，JOIN 会话校验属主。
     *
     * @param conversationId 会话 id
     * @param inputMessageId 输入消息 id
     * @param tenantId 生成所属租户
     * @return 存在活动占位时为 true
     */
    @Override
    public boolean hasRunning(
            String conversationId, String inputMessageId, TenantId tenantId, long ownerUserId) {
        TenantScope.requireMatches(tenantId);
        Integer count =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM CHAT_GENERATION_ACTIVE a JOIN CHAT_CONVERSATION c"
                                + " ON c.ID=a.CONVERSATION_ID WHERE a.CONVERSATION_ID=? AND"
                                + " a.INPUT_MESSAGE_ID=? AND a.TENANT_ID=? AND c.OWNER_USER_ID=?",
                        Integer.class,
                        conversationId,
                        inputMessageId,
                        tenantId.value(),
                        ownerUserId);
        return count != null && count > 0;
    }

    /**
     * 查 CHAT_GENERATION_ACTIVE 中该会话 + 租户下是否存在任意活动占位，JOIN 会话校验属主。
     *
     * @param conversationId 会话 id
     * @param tenantId 生成所属租户
     * @return 存在活动占位时为 true
     */
    @Override
    public boolean hasRunningConversation(
            String conversationId, TenantId tenantId, long ownerUserId) {
        TenantScope.requireMatches(tenantId);
        Integer count =
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM CHAT_GENERATION_ACTIVE a JOIN CHAT_CONVERSATION c"
                                + " ON c.ID=a.CONVERSATION_ID WHERE a.CONVERSATION_ID=? AND"
                                + " a.TENANT_ID=? AND c.OWNER_USER_ID=?",
                        Integer.class,
                        conversationId,
                        tenantId.value(),
                        ownerUserId);
        return count != null && count > 0;
    }

    /**
     * 查会话内全部生成记录，按 CREATED_AT、ID 升序；JOIN 会话校验租户与属主。
     *
     * @param conversationId 会话 id
     * @param tenantId 生成所属租户
     * @param limit 最多返回条数，钳制到 1..1000
     * @return 生成运行列表，无数据时为空列表
     */
    @Override
    public List<GenerationRun> listConversation(
            String conversationId, TenantId tenantId, long ownerUserId, int limit) {
        TenantScope.requireMatches(tenantId);
        return jdbc.query(
                "SELECT g.* FROM CHAT_GENERATION_RUN g JOIN CHAT_CONVERSATION c ON"
                        + " c.ID=g.CONVERSATION_ID WHERE g.CONVERSATION_ID=? AND g.TENANT_ID=?"
                        + " AND c.OWNER_USER_ID=? ORDER BY g.CREATED_AT,g.ID LIMIT ?",
                this::map,
                conversationId,
                tenantId.value(),
                ownerUserId,
                Math.min(Math.max(limit, 1), 1000));
    }

    /**
     * 扫描最多一百条超时的待执行或运行中生成，在各自租户事务内恢复终态并清理占位。
     *
     * @param timeoutMs 判定生成未更新超时的毫秒数，实际宽限期不少于一秒
     * @return 成功恢复的生成及其配额释放所需信息
     */
    @Override
    public List<RecoveredGeneration> recoverStaleGenerations(long timeoutMs) {
        long grace = Math.max(1000L, timeoutMs);
        Timestamp cutoff = Timestamp.from(Instant.now().minusMillis(grace));
        List<StaleGeneration> stale =
                jdbc.query(
                        "SELECT g.*,c.OWNER_USER_ID FROM CHAT_GENERATION_RUN g JOIN"
                            + " CHAT_CONVERSATION c ON c.ID=g.CONVERSATION_ID WHERE g.STATUS IN"
                            + " ('CREATED','RUNNING') AND g.UPDATED_AT<? ORDER BY g.UPDATED_AT,g.ID"
                            + " LIMIT 100",
                        (rs, rowNum) -> {
                            GenerationRun run = map(rs, rowNum);
                            long tenantId = rs.getLong("TENANT_ID");
                            if (tenantId <= 0) tenantId = tenantForGeneration(run.id());
                            return new StaleGeneration(
                                    run, rs.getLong("OWNER_USER_ID"), tenantId);
                        },
                        cutoff);
        List<RecoveredGeneration> recovered = new ArrayList<>();
        for (StaleGeneration abandoned : stale) {
            TenantScope.withTenant(
                            new TenantId(abandoned.tenantId()),
                            () ->
                                    transactions.executeNew(
                                            () -> recoverOneStaleGeneration(abandoned)))
                    .ifPresent(recovered::add);
        }
        return List.copyOf(recovered);
    }

    private Optional<RecoveredGeneration> recoverOneStaleGeneration(StaleGeneration abandoned) {
        GenerationRun current = abandoned.run();
        GenerationRun failed = current.transition(GenerationStatus.FAILED);
        failed =
                new GenerationRun(
                        failed.id(),
                        failed.conversationId(),
                        failed.inputMessageId(),
                        failed.assistantMessageId(),
                        failed.speakerId(),
                        failed.platform(),
                        failed.model(),
                        failed.status(),
                        failed.promptTokens(),
                        failed.completionTokens(),
                        Duration.between(current.createdAt(), Instant.now()).toMillis(),
                        "SERVICE_RESTART",
                        failed.lastEventSequence(),
                        false,
                        failed.version(),
                        failed.createdAt(),
                        Instant.now(),
                        failed.runtimeRunId());
        if (update(failed, current.version()) != 1) return Optional.empty();
        enqueueGenerationPostProcessing(failed, new TenantId(abandoned.tenantId()), abandoned.ownerUserId());
        if (failed.runtimeRunId() != null && !failed.runtimeRunId().isBlank()) {
            try {
                AiRun run =
                        runtimeRuns
                                .find(
                                        failed.runtimeRunId(),
                                        new TenantId(abandoned.tenantId()),
                                        abandoned.ownerUserId())
                                .orElse(null);
                if (run != null
                        && run.status() != AiRunStatus.COMPLETED
                        && run.status() != AiRunStatus.FAILED
                        && run.status() != AiRunStatus.CANCELLED) {
                    AiRun failedRun =
                            new AiRun(
                                    run.id(),
                                    run.tenantId(),
                                    run.ownerUserId(),
                                    run.appId(),
                                    run.appVersionId(),
                                    run.sourceType(),
                                    run.sourceId(),
                                    run.parentRunId(),
                                    run.traceId(),
                                    run.conversationId(),
                                    run.generationId(),
                                    run.executionId(),
                                    run.model(),
                                    run.promptHash(),
                                    AiRunStatus.FAILED,
                                    run.promptTokens(),
                                    run.completionTokens(),
                                    run.estimatedUsage(),
                                    run.costSnapshot(),
                                    run.createdAt(),
                                    Instant.now(),
                                    "SERVICE_RESTART",
                                    run.version() + 1,
                                    run.lastEventSeq());
                    runtimeRuns.updateTerminalAndAppend(
                            failedRun,
                            run.version(),
                            AiRunEventType.RUN_FAILED,
                            "{\"errorCode\":\"SERVICE_RESTART\"}",
                            true);
                }
            } catch (RuntimeException recoveryFailure) {
                log.warn(
                        "服务重启恢复时 runtime 终态更新失败 generationId={} conversationId={}"
                                + " runtimeRunId={} tenantId={} ownerUserId={}",
                        failed.id(),
                        failed.conversationId(),
                        failed.runtimeRunId(),
                        abandoned.tenantId(),
                        abandoned.ownerUserId(),
                        recoveryFailure);
            }
        }
        return Optional.of(
                new RecoveredGeneration(
                        failed, new TenantId(abandoned.tenantId()), abandoned.ownerUserId()));
    }

    @Override
    public int touchRunning(String generationId, TenantId tenantId) {
        TenantScope.requireMatches(tenantId);
        return jdbc.update(
                "UPDATE CHAT_GENERATION_RUN SET UPDATED_AT=? WHERE ID=? AND TENANT_ID=? AND STATUS='RUNNING'",
                ts(Instant.now()),
                generationId,
                tenantId.value());
    }

    @Override
    @Transactional
    public int update(GenerationRun g, long expectedVersion) {
        TenantId currentTenant = TenantScope.current().orElse(null);
        if (currentTenant != null) {
            boolean terminal =
                    g.status() == GenerationStatus.COMPLETED
                            || g.status() == GenerationStatus.FAILED
                            || g.status() == GenerationStatus.CANCELLED;
            int updated =
                    jdbc.update(
                            "UPDATE CHAT_GENERATION_RUN SET"
                                    + " STATUS=?,PROMPT_TOKENS=?,COMPLETION_TOKENS=?,LATENCY_MS=?,ERROR_CODE=?,LAST_EVENT_SEQUENCE=?,CANCEL_REQUESTED=?,VERSION=?,UPDATED_AT=?,RUNTIME_RUN_ID=COALESCE(?,RUNTIME_RUN_ID)"
                                    + " WHERE ID=? AND TENANT_ID=? AND VERSION=?"
                                    + " AND STATUS IN ('CREATED','RUNNING')",
                            g.status().name(),
                            g.promptTokens(),
                            g.completionTokens(),
                            g.latencyMs(),
                            g.errorCode(),
                            g.lastEventSequence(),
                            g.cancelRequested(),
                            g.version(),
                            ts(g.updatedAt()),
                            g.runtimeRunId(),
                            g.id(),
                            currentTenant.value(),
                            expectedVersion);
            if (updated == 1
                    && (g.status() == GenerationStatus.COMPLETED
                            || g.status() == GenerationStatus.FAILED
                            || g.status() == GenerationStatus.CANCELLED)) {
                jdbc.update(
                        "DELETE FROM CHAT_GENERATION_ACTIVE WHERE GENERATION_ID=? AND TENANT_ID=?",
                        g.id(),
                        currentTenant.value());
            }
            return updated;
        }
        boolean terminal =
                g.status() == GenerationStatus.COMPLETED
                        || g.status() == GenerationStatus.FAILED
                        || g.status() == GenerationStatus.CANCELLED;
        int updated =
                jdbc.update(
                        "UPDATE CHAT_GENERATION_RUN SET"
                            + " STATUS=?,PROMPT_TOKENS=?,COMPLETION_TOKENS=?,LATENCY_MS=?,ERROR_CODE=?,LAST_EVENT_SEQUENCE=?,CANCEL_REQUESTED=?,VERSION=?,UPDATED_AT=?,RUNTIME_RUN_ID=COALESCE(?,RUNTIME_RUN_ID)"
                            + " WHERE ID=? AND VERSION=? AND STATUS IN ('CREATED','RUNNING')",
                        g.status().name(),
                        g.promptTokens(),
                        g.completionTokens(),
                        g.latencyMs(),
                        g.errorCode(),
                        g.lastEventSequence(),
                        g.cancelRequested(),
                        g.version(),
                        ts(g.updatedAt()),
                        g.runtimeRunId(),
                        g.id(),
                        expectedVersion);
        if (updated == 1
                && (g.status() == GenerationStatus.COMPLETED
                        || g.status() == GenerationStatus.FAILED
                        || g.status() == GenerationStatus.CANCELLED)) {
            jdbc.update("DELETE FROM CHAT_GENERATION_ACTIVE WHERE GENERATION_ID=?", g.id());
        }
        return updated;
    }

    /**
     * 查生成关联的 runtime run 与会话属主（生成不存在抛 IllegalArgumentException，
     * 未关联 runtime run 抛 IllegalStateException），事件类型映射为 AiRunEventType 后
     * 由 runtime 侧分配序号追加；e 自身的 sequence 不落库。
     *
     * @param e 待追加的生成事件（类型与载荷）
     * @param tenantId 生成所属租户
     */
    @Override
    public void appendEvent(GenerationEvent e, TenantId tenantId) {
        TenantScope.requireMatches(tenantId);
        GenerationRuntimeLink link = runtimeLink(e.generationRunId(), tenantId);
        runtimeRuns.appendNextEvent(
                link.runtimeRunId(),
                tenantId,
                link.ownerUserId(),
                runtimeType(e.type()),
                e.payload(),
                true,
                e.createdAt());
    }

    /**
     * 从 AI_RUN_EVENT 读取事件：JOIN 生成记录限定 runtime run，双重校验事件与生成的租户并校验会话属主，
     * 按 SEQ 升序返回 SEQ 大于 afterSequence 的部分，类型反向映射（未知类型归 METADATA）。
     *
     * @param generationId 生成运行 id
     * @param tenantId 生成所属租户
     * @param afterSequence 只返回序号大于该值的事件
     * @param limit 最多返回条数，钳制到 1..1000
     * @return 事件列表，无新事件时为空列表
     */
    @Override
    public List<GenerationEvent> listEvents(
            String generationId, TenantId tenantId, long ownerUserId, int afterSequence, int limit) {
        TenantScope.requireMatches(tenantId);
        return jdbc.query(
                "SELECT e.SEQ,e.TYPE,e.PAYLOAD,e.CREATED_AT FROM AI_RUN_EVENT e JOIN"
                    + " CHAT_GENERATION_RUN g ON g.RUNTIME_RUN_ID=e.RUN_ID JOIN CHAT_CONVERSATION c"
                    + " ON c.ID=g.CONVERSATION_ID WHERE e.GENERATION_ID=?"
                    + " AND e.TENANT_ID=? AND g.TENANT_ID=? AND c.OWNER_USER_ID=? AND e.SEQ>?"
                    + " ORDER BY e.SEQ LIMIT ?",
                (r, n) ->
                        new GenerationEvent(
                                generationId,
                                r.getInt("SEQ"),
                                generationType(r.getString("TYPE")),
                                r.getString("PAYLOAD"),
                                r.getTimestamp("CREATED_AT").toInstant()),
                generationId,
                tenantId.value(),
                tenantId.value(),
                ownerUserId,
                afterSequence,
                Math.min(Math.max(limit, 1), 1000));
    }

    /**
     * 查该生成在 AI_RUN_EVENT 中的最大 SEQ 并加一（无事件时为 0）；
     * 仅为预估，实际追加序号由 runtime 侧分配。
     *
     * @param generationId 生成运行 id
     * @param tenantId 生成所属租户
     * @return 下一个事件序号
     */
    public int nextEventSequence(String generationId, TenantId tenantId, long ownerUserId) {
        TenantScope.requireMatches(tenantId);
        Integer max =
                jdbc.queryForObject(
                        "SELECT COALESCE(MAX(e.SEQ),-1)+1 FROM AI_RUN_EVENT e JOIN"
                                + " CHAT_GENERATION_RUN g ON g.RUNTIME_RUN_ID=e.RUN_ID JOIN"
                                + " CHAT_CONVERSATION c ON c.ID=g.CONVERSATION_ID WHERE"
                                + " e.GENERATION_ID=? AND e.TENANT_ID=? AND g.TENANT_ID=?"
                                + " AND c.OWNER_USER_ID=?",
                        Integer.class,
                        generationId,
                        tenantId.value(),
                        tenantId.value(),
                        ownerUserId);
        return max == null ? 0 : max;
    }

    private GenerationRuntimeLink runtimeLink(String generationId, TenantId tenantId) {
        GenerationRuntimeLink link =
                jdbc.query(
                        "SELECT g.RUNTIME_RUN_ID,c.OWNER_USER_ID FROM CHAT_GENERATION_RUN g JOIN"
                                + " CHAT_CONVERSATION c ON c.ID=g.CONVERSATION_ID WHERE g.ID=? AND"
                                + " g.TENANT_ID=?",
                        rs ->
                                rs.next()
                                        ? new GenerationRuntimeLink(
                                                rs.getString("RUNTIME_RUN_ID"),
                                                rs.getLong("OWNER_USER_ID"))
                                        : null,
                        generationId,
                        tenantId.value());
        if (link == null) throw new IllegalArgumentException("generation not found");
        return link;
    }

    private long tenantForGeneration(String generationId) {
        Long tenantId =
                jdbc.queryForObject(
                        "SELECT TENANT_ID FROM CHAT_GENERATION_RUN WHERE ID=?",
                        Long.class,
                        generationId);
        if (tenantId == null || tenantId <= 0) {
            throw new IllegalStateException("generation tenant not found");
        }
        return tenantId;
    }

    private void enqueueGenerationPostProcessing(
            GenerationRun run, TenantId tenantId, long ownerUserId) {
        jdbc.update(
                "INSERT INTO CHAT_GENERATION_POSTPROCESSING (GENERATION_ID,TENANT_ID,OWNER_USER_ID,QUOTA_ACTION,USAGE_ACTION,QUOTA_DONE,USAGE_DONE,ATTEMPTS,NEXT_ATTEMPT_AT,CREATED_AT) VALUES (?,?,?,?,?,?,?,?,?,?)",
                run.id(),
                tenantId.value(),
                ownerUserId,
                "RELEASE",
                "FAILED",
                false,
                false,
                0,
                ts(Instant.now()),
                ts(Instant.now()));
    }

    private AiRunEventType runtimeType(GenerationEventType type) {
        return switch (type) {
            case STARTED -> AiRunEventType.RUN_STARTED;
            case BLOCK_STARTED -> AiRunEventType.MODEL_BLOCK_STARTED;
            case DELTA -> AiRunEventType.MODEL_DELTA;
            case METADATA -> AiRunEventType.TURN_STARTED;
            case REASONING_DELTA -> AiRunEventType.MODEL_REASONING_DELTA;
            case TOOL_CALL -> AiRunEventType.MODEL_TOOL_CALL_DELTA;
            case BLOCK_COMPLETED -> AiRunEventType.MODEL_BLOCK_COMPLETED;
            case USAGE -> AiRunEventType.MODEL_USAGE;
            case COMPLETED -> AiRunEventType.RUN_COMPLETED;
            case FAILED -> AiRunEventType.RUN_FAILED;
            case CANCELLED -> AiRunEventType.RUN_CANCELLED;
        };
    }

    private GenerationEventType generationType(String type) {
        return switch (AiRunEventType.valueOf(type)) {
            case RUN_STARTED -> GenerationEventType.STARTED;
            case MODEL_BLOCK_STARTED -> GenerationEventType.BLOCK_STARTED;
            case MODEL_DELTA -> GenerationEventType.DELTA;
            case MODEL_REASONING_DELTA -> GenerationEventType.REASONING_DELTA;
            case MODEL_TOOL_CALL_DELTA -> GenerationEventType.TOOL_CALL;
            case MODEL_BLOCK_COMPLETED, MODEL_COMPLETED -> GenerationEventType.BLOCK_COMPLETED;
            case MODEL_USAGE -> GenerationEventType.USAGE;
            case RUN_COMPLETED -> GenerationEventType.COMPLETED;
            case RUN_FAILED -> GenerationEventType.FAILED;
            case RUN_CANCELLED -> GenerationEventType.CANCELLED;
            default -> GenerationEventType.METADATA;
        };
    }

    /**
     * 生成关联的 runtime run 与会话属主；构造时校验 runtimeRunId 非空，未关联即抛 IllegalStateException。
     */
    private record GenerationRuntimeLink(String runtimeRunId, long ownerUserId) {
        private GenerationRuntimeLink {
            if (runtimeRunId == null || runtimeRunId.isBlank())
                throw new IllegalStateException("generation runtime run is not linked");
        }
    }

    private GenerationRun map(ResultSet r, int n) throws java.sql.SQLException {
        return new GenerationRun(
                r.getString("ID"),
                r.getString("CONVERSATION_ID"),
                r.getString("INPUT_MESSAGE_ID"),
                r.getString("ASSISTANT_MESSAGE_ID"),
                r.getString("SPEAKER_ID"),
                r.getString("PLATFORM"),
                r.getString("MODEL"),
                GenerationStatus.valueOf(r.getString("STATUS")),
                r.getLong("PROMPT_TOKENS"),
                r.getLong("COMPLETION_TOKENS"),
                r.getLong("LATENCY_MS"),
                r.getString("ERROR_CODE"),
                r.getInt("LAST_EVENT_SEQUENCE"),
                r.getBoolean("CANCEL_REQUESTED"),
                r.getLong("VERSION"),
                r.getTimestamp("CREATED_AT").toInstant(),
                r.getTimestamp("UPDATED_AT").toInstant(),
                r.getString("RUNTIME_RUN_ID"));
    }

    /**
     * 超时扫描命中的待回收生成，连同其属主与租户（回收时逐条切换租户上下文）。
     */
    private record StaleGeneration(GenerationRun run, long ownerUserId, long tenantId) {}

    private static Timestamp ts(Instant i) {
        return Timestamp.from(i == null ? Instant.now() : i);
    }
}
