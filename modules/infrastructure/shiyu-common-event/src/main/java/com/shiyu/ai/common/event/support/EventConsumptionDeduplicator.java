package com.shiyu.ai.common.event.support;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Objects;

/**
 * 事件消费幂等去重：以 eventId 为主键落 {@code shiyu_event_inbox} 表，首次插入成功
 * 才放行处理，重复投递被主键冲突挡下。
 */
public final class EventConsumptionDeduplicator {

    /**
     * inbox 表的读写通道。
     */
    private final JdbcTemplate jdbc;

    /**
     * 保存 JdbcTemplate（为 null 抛 NullPointerException）并幂等创建 inbox 表。
     *
     * @param jdbc inbox 表的读写通道
     */
    public EventConsumptionDeduplicator(JdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "JdbcTemplate must not be null");
        jdbc.execute(
                """
                CREATE TABLE IF NOT EXISTS shiyu_event_inbox (
                    event_id VARCHAR(64) PRIMARY KEY,
                    consumed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                )
                """);
    }

    /**
     * 登记 eventId 并判断是否首次见到：插入成功返回 true，调用方应处理该事件；
     * 主键冲突（已消费过）或 eventId 为空白返回 false，调用方应跳过。注意登记即占位，
     * 处理失败后重投也会被判为重复。
     *
     * @param eventId 事件信封的唯一标识
     * @return true 表示首次见到、应处理；false 表示重复或无效、应跳过
     */
    public boolean firstSeen(String eventId) {
        if (eventId == null || eventId.isBlank()) return false;
        try {
            return jdbc.update(
                            "INSERT INTO shiyu_event_inbox (event_id, consumed_at) VALUES (?,"
                                    + " CURRENT_TIMESTAMP)",
                            eventId)
                    == 1;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }
}
