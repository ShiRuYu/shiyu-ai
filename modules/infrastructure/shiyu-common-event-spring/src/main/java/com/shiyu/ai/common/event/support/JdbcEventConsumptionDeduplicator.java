package com.shiyu.ai.common.event.support;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Objects;

/**
 * JDBC 消费去重实现：以 (consumer, event_id) 为主键落 {@code shiyu_event_inbox}
 * 表，首次插入成功才放行处理，重复投递被主键冲突挡下；不同消费组各记一行。
 */
public final class JdbcEventConsumptionDeduplicator implements EventConsumptionDeduplicator {

    /**
     * inbox 表的读写通道。
     */
    private final JdbcTemplate jdbc;

    /**
     * 保存 JdbcTemplate（为 null 抛 NullPointerException）并幂等创建 inbox 表。
     *
     * @param jdbc inbox 表的读写通道
     */
    public JdbcEventConsumptionDeduplicator(JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "JdbcTemplate must not be null");
        jdbc.execute(
                """
                CREATE TABLE IF NOT EXISTS shiyu_event_inbox (
                    consumer VARCHAR(128) NOT NULL,
                    event_id VARCHAR(64) NOT NULL,
                    consumed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (consumer, event_id)
                )
                """);
        // 旧表只有 event_id 主键：补 consumer 列与复合唯一索引。旧主键仍会挡住
        // 第二个消费组登记同一事件，存量库需人工重建该表主键（见模块 README）。
        jdbc.execute(
                "ALTER TABLE shiyu_event_inbox ADD COLUMN IF NOT EXISTS consumer"
                        + " VARCHAR(128) NOT NULL DEFAULT 'default'");
        try {
            jdbc.execute(
                    "CREATE UNIQUE INDEX IF NOT EXISTS uk_shiyu_event_inbox_consumer_event"
                            + " ON shiyu_event_inbox (consumer, event_id)");
        } catch (DataAccessException ignored) {
            // 个别数据库不支持 CREATE INDEX IF NOT EXISTS；复合主键已保证新表语义。
        }
    }

    /**
     * 登记 (consumer, eventId)：插入成功返回 true，调用方应处理；主键冲突
     * （该消费组已消费过）或参数空白返回 false，调用方应跳过。
     *
     * @param consumer 消费组标识
     * @param eventId 事件信封的唯一标识
     * @return true 表示该消费组首次见到、应处理；false 表示重复或无效、应跳过
     */
    @Override
    public boolean firstSeen(String consumer, String eventId) {
        if (consumer == null || consumer.isBlank() || eventId == null || eventId.isBlank()) {
            return false;
        }
        try {
            return jdbc.update(
                            "INSERT INTO shiyu_event_inbox (consumer, event_id, consumed_at)"
                                    + " VALUES (?, ?, CURRENT_TIMESTAMP)",
                            consumer,
                            eventId)
                    == 1;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }
}
