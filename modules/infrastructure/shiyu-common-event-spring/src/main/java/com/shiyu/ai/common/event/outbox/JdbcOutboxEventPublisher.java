package com.shiyu.ai.common.event.outbox;

import com.shiyu.ai.common.foundation.utils.Ids;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.common.event.config.EventInfrastructureProperties;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * outbox 发布基类：{@code publish} 把信封 JSON 写入 {@code shiyu_event_outbox} 表，
 * 并提供 Kafka 与 JDBC outbox 两路 relay 共用的取行、认领、退避与行状态更新；
 * 自身不投递，投递到哪由子类 relay 决定。
 */
@Slf4j
public class JdbcOutboxEventPublisher implements DomainEventPublisher {

    /**
     * outbox 表的读写通道。
     */
    protected final JdbcTemplate jdbc;
    /**
     * 事件配置，提供 relay 批量、租约、退避与尝试上限。
     */
    protected final EventInfrastructureProperties properties;
    /**
     * 实例标识，用于 relay 认领行的 claimed_by，便于排查哪台实例持有租约。
     */
    protected final String instanceId = Ids.hyphenated();

    /**
     * 保存依赖并幂等建表/补列（initializeSchema），使首次 publish 前 outbox 表结构就绪。
     *
     * @param jdbc outbox 表的读写通道
     * @param properties 事件配置，提供 relay 参数
     */
    public JdbcOutboxEventPublisher(JdbcTemplate jdbc, EventInfrastructureProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
        initializeSchema();
    }

    /**
     * 校验信封租户与当前租户作用域一致后，把信封全文 JSON 插入 outbox 行
     * （published_at 为空、attempts 为 0），等待子类 relay 投递。
     *
     * <p>payload 顶层注入 {@code eventType}：信封的 eventType 是派生方法、不保证
     * 出现在序列化结果里，而 Kafka 消费端只有消息体、没有 outbox 行的 event_type
     * 列可对照，必须靠 payload 自带类型分流到对应消费端（用量 / Agent / 审计），
     * 否则非用量事件会被用量消费端误判为残缺消息。消费端反序列化信封时忽略该
     * 额外字段；存量无 eventType 的 payload 由消费端按形状推断兼容。
     *
     * <p>写入参与调用方事务（REQUIRED）：调用方在事务内时 outbox 行随业务写一起提交或回滚；
     * 无调用方事务时本次写入自成一个事务。
     *
     * @param event 待落 outbox 的信封，tenantId 必填且须与当前租户作用域一致
     */
    @Override
    @Transactional
    public void publish(DomainEventEnvelope<?> event) {
        if (event == null || event.tenantId() == null) {
            throw new IllegalArgumentException("event tenantId is required");
        }
        TenantScope.requireMatches(event.tenantId());
        String eventId = event.eventId();
        jdbc.update(
                """
                INSERT INTO shiyu_event_outbox
                    (event_id, event_type, tenant_id, user_id, correlation_id,
                     occurred_at, payload, created_at, published_at, attempts)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, 0)
                """,
                eventId,
                event.eventType(),
                event.tenantId().value(),
                event.userId().value(),
                event.correlationId().value(),
                Timestamp.from(event.occurredAt()),
                payloadWithEventType(event),
                Timestamp.from(Instant.now()));
    }

    /**
     * 序列化信封并在 JSON 顶层注入 eventType，使 payload 自带类型供消费端分流；
     * 序列化结果不是 JSON 对象时原样返回（信封恒为对象，此为防御分支）。
     */
    private static String payloadWithEventType(DomainEventEnvelope<?> event) {
        String payload = JSONUtils.toJsonString(event);
        try {
            JsonNode root = JSONUtils.getObjectMapper().readTree(payload);
            if (root instanceof ObjectNode objectNode) {
                objectNode.put("eventType", event.eventType());
                return JSONUtils.getObjectMapper().writeValueAsString(objectNode);
            }
            return payload;
        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }
    }

    // ======================== relay 共享机制 ========================
    // Kafka 与 JDBC outbox 两路 relay 共用同一套认领/退避/行状态逻辑：
    // 取行、认领、退避秒数、投递成功/重试/死信终态的更新语句都在这里，两路只差“投递到哪”。

    /**
     * 取一批待 relay 的行：未发布、未进死信终态、已到重试时间且当前无人持有租约，按创建时间排序。
     */
    protected List<Map<String, Object>> fetchPendingRows(int batchSize) {
        Timestamp nowTs = Timestamp.from(Instant.now());
        return jdbc.queryForList(
                """
                SELECT event_id, event_type, tenant_id, user_id, correlation_id,
                       occurred_at, payload, attempts, last_error
                FROM shiyu_event_outbox
                WHERE published_at IS NULL AND dead_lettered_at IS NULL
                  AND (next_attempt_at IS NULL OR next_attempt_at <= ?)
                  AND (claimed_until IS NULL OR claimed_until <= ?)
                ORDER BY created_at
                LIMIT ?
                """,
                nowTs,
                nowTs,
                Math.max(1, batchSize));
    }

    /**
     * 原子认领一行：只有未发布、未进死信终态、已到重试时间且 claimed_until 为空或已过期的行才能被认领，认领时 attempts + 1；
     * 返回 false 说明该行已被其他实例抢先，调用方应跳过。
     */
    protected boolean tryClaim(String eventId, Timestamp leaseUntil, Timestamp nowTs) {
        int claimed =
                jdbc.update(
                        "UPDATE shiyu_event_outbox SET attempts = attempts + 1, claimed_by = ?,"
                                + " claimed_until = ? WHERE event_id = ?"
                                + " AND published_at IS NULL AND dead_lettered_at IS NULL"
                                + " AND (next_attempt_at IS NULL OR next_attempt_at <= ?)"
                                + " AND (claimed_until IS NULL OR claimed_until <= ?)",
                        instanceId,
                        leaseUntil,
                        eventId,
                        nowTs,
                        nowTs);
        return claimed == 1;
    }

    /**
     * 指数退避秒数：base * 2^(attempts-1)，封顶 relayBackoffMaxSeconds。
     */
    protected long backoffSeconds(int attempts) {
        long base = Math.max(1, properties.getRelayBackoffBaseSeconds());
        long max = Math.max(base, properties.getRelayBackoffMaxSeconds());
        long backoff = base;
        for (int i = 1; i < attempts && backoff < max; i++) {
            backoff = Math.min(max, backoff * 2);
        }
        return backoff;
    }

    /**
     * 投递成功：置 published_at 并释放认领。带 claimed_by fencing：租约已易主或行已终态时不更新并返回 false。
     */
    protected boolean markPublished(String eventId, Instant now) {
        return jdbc.update(
                        "UPDATE shiyu_event_outbox SET published_at = ?, claimed_by = NULL,"
                                + " claimed_until = NULL WHERE event_id = ? AND claimed_by = ?"
                                + " AND published_at IS NULL AND dead_lettered_at IS NULL",
                        Timestamp.from(now),
                        eventId,
                        instanceId)
                == 1;
    }

    /**
     * 投递失败：记错、写下次重试时间（指数退避）、释放认领。
     *
     * @param eventId 事件标识
     * @param errorSummary 异常类名与截断消息组成的摘要，见 {@link #errorSummary(Throwable)}
     * @param nextAttemptAt 下次重试时间
     */
    protected boolean markRetry(String eventId, String errorSummary, Instant nextAttemptAt) {
        return jdbc.update(
                        "UPDATE shiyu_event_outbox SET last_error = ?, next_attempt_at = ?,"
                                + " claimed_by = NULL, claimed_until = NULL WHERE event_id = ?"
                                + " AND claimed_by = ? AND published_at IS NULL"
                                + " AND dead_lettered_at IS NULL",
                        errorSummary,
                        Timestamp.from(nextAttemptAt),
                        eventId,
                        instanceId)
                == 1;
    }

    /**
     * 进入死信终态：置 dead_lettered_at 并释放认领，payload 仍保留在行内供人工恢复。
     *
     * @param eventId 事件标识
     * @param errorSummary 落入 last_error 的摘要；传上一次的 last_error 可保留根因，
     *     传 null 则清空
     * @param now 死信终态时间
     */
    protected boolean markDeadLettered(String eventId, String errorSummary, Instant now) {
        return jdbc.update(
                        "UPDATE shiyu_event_outbox SET last_error = ?, dead_lettered_at = ?,"
                                + " claimed_by = NULL, claimed_until = NULL WHERE event_id = ?"
                                + " AND claimed_by = ? AND published_at IS NULL"
                                + " AND dead_lettered_at IS NULL",
                        errorSummary,
                        Timestamp.from(now),
                        eventId,
                        instanceId)
                == 1;
    }

    /**
     * 清理保留期外的已发布行，防止 outbox 表无限累积；死信终态行保留供人工恢复。
     * relay 每轮调用，删除失败只记日志不打断投递。
     */
    protected void purgePublished() {
        try {
            jdbc.update(
                    "DELETE FROM shiyu_event_outbox WHERE published_at IS NOT NULL"
                            + " AND published_at < ?",
                    Timestamp.from(
                            Instant.now()
                                    .minusSeconds(
                                            Math.max(1, properties.getPublishedRetentionDays())
                                                    * 86400L)));
        } catch (DataAccessException purgeError) {
            log.warn("outbox published-row purge failed", purgeError);
        }
    }

    /**
     * 解包异步包装异常：{@link ExecutionException}/{@link CompletionException} 只承载
     * 真实失败，逐层剥到根因；无 cause 时保留包装本身。
     *
     * @param error 原始异常，可为 null
     * @return 根因异常，入参为 null 时返回 null
     */
    protected static Throwable unwrap(Throwable error) {
        Throwable current = error;
        while ((current instanceof ExecutionException
                        || current instanceof CompletionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    /**
     * 生成落入 last_error 的错误摘要：解包后的异常类名加截断消息（上限 500 字符），
     * 只存类名看不出订阅者/broker 为什么失败；消息为空时只存类名。
     *
     * @param error 原始异常，可为 null
     * @return 类名或「类名: 消息」摘要，入参为 null 时返回 null
     */
    protected static String errorSummary(Throwable error) {
        Throwable root = unwrap(error);
        if (root == null) {
            return null;
        }
        String type = root.getClass().getSimpleName();
        String message = root.getMessage();
        if (message == null || message.isBlank()) {
            return type;
        }
        String trimmed = message.strip();
        if (trimmed.length() > 500) {
            trimmed = trimmed.substring(0, 500) + "...";
        }
        return type + ": " + trimmed;
    }

    private void initializeSchema() {
        jdbc.execute(
                """
                CREATE TABLE IF NOT EXISTS shiyu_event_outbox (
                    event_id VARCHAR(64) PRIMARY KEY,
                    event_type VARCHAR(255) NOT NULL,
                    tenant_id BIGINT NOT NULL,
                    user_id BIGINT NOT NULL,
                    correlation_id VARCHAR(255) NOT NULL,
                    occurred_at TIMESTAMP NOT NULL,
                    payload TEXT NOT NULL,
                    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    published_at TIMESTAMP NULL,
                    dead_lettered_at TIMESTAMP NULL,
                    attempts INTEGER NOT NULL DEFAULT 0,
                    last_error TEXT NULL
                )
                """);
        jdbc.execute(
                "ALTER TABLE shiyu_event_outbox ADD COLUMN IF NOT EXISTS dead_lettered_at TIMESTAMP"
                        + " NULL");
        // relay 认领与退避字段：claimed_by/claimed_until 构成租约，next_attempt_at 是下次重试时间。
        jdbc.execute(
                "ALTER TABLE shiyu_event_outbox ADD COLUMN IF NOT EXISTS claimed_by VARCHAR(64)"
                        + " NULL");
        jdbc.execute(
                "ALTER TABLE shiyu_event_outbox ADD COLUMN IF NOT EXISTS claimed_until TIMESTAMP"
                        + " NULL");
        jdbc.execute(
                "ALTER TABLE shiyu_event_outbox ADD COLUMN IF NOT EXISTS next_attempt_at TIMESTAMP"
                        + " NULL");
        try {
            jdbc.execute(
                    "CREATE INDEX IF NOT EXISTS idx_shiyu_event_outbox_pending"
                            + " ON shiyu_event_outbox (published_at, dead_lettered_at,"
                            + " next_attempt_at, claimed_until, created_at)");
        } catch (DataAccessException ignored) {
            // 个别数据库不支持 CREATE INDEX IF NOT EXISTS；无索引只影响 relay 扫描性能。
        }
    }
}
