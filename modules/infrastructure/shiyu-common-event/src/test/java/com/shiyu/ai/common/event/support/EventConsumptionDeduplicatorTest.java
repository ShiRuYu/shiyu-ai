package com.shiyu.ai.common.event.support;

import static org.assertj.core.api.Assertions.assertThat;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 验证事件消费去重器：同一事件只接受一次。
 */
class EventConsumptionDeduplicatorTest {

    @Test
    void acceptsAnEventOnlyOnce() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:event-inbox;DB_CLOSE_DELAY=-1");
        EventConsumptionDeduplicator deduplicator =
                new EventConsumptionDeduplicator(new JdbcTemplate(dataSource));

        assertThat(deduplicator.firstSeen("event-1")).isTrue();
        assertThat(deduplicator.firstSeen("event-1")).isFalse();
        assertThat(deduplicator.firstSeen(" ")).isFalse();
    }
}
