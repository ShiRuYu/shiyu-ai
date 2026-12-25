package com.shiyu.ai.common.event.outbox;

import static org.assertj.core.api.Assertions.assertThat;

import com.shiyu.ai.common.event.config.EventInfrastructureProperties;
import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.kernel.event.DomainEvent;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

/**
 * 验证 Jdbc Outbox 写入参与调用方事务：业务事务回滚时 outbox 行一起消失，提交时一起落库。
 */
class JdbcOutboxEventPublisherTransactionTest {

    @AfterEach
    void clearTenantScope() {
        TenantScope.clear();
    }

    @Test
    void publishRollsBackWithBusinessTransaction() {
        Fixture fixture = new Fixture();
        TransactionTemplate transactions =
                new TransactionTemplate(new DataSourceTransactionManager(fixture.dataSource));
        TenantScope.set(new TenantId(1L));
        try {
            transactions.execute(
                    status -> {
                        fixture.publisher.publish(fixture.envelope());
                        assertThat(fixture.count()).isEqualTo(1);
                        status.setRollbackOnly();
                        return null;
                    });
        } finally {
            TenantScope.clear();
        }

        assertThat(fixture.count()).isEqualTo(0);
    }

    @Test
    void publishCommitsWithBusinessTransaction() {
        Fixture fixture = new Fixture();
        TransactionTemplate transactions =
                new TransactionTemplate(new DataSourceTransactionManager(fixture.dataSource));
        TenantScope.set(new TenantId(1L));
        try {
            transactions.execute(
                    status -> {
                        fixture.publisher.publish(fixture.envelope());
                        return null;
                    });
        } finally {
            TenantScope.clear();
        }

        assertThat(fixture.count()).isEqualTo(1);
    }

    private static class Fixture {
        final JdbcDataSource dataSource = newDataSource();
        final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        final JdbcOutboxEventPublisher publisher =
                new JdbcOutboxEventPublisher(jdbc, new EventInfrastructureProperties());

        int count() {
            return jdbc.queryForObject("SELECT COUNT(*) FROM shiyu_event_outbox", Integer.class);
        }

        DomainEventEnvelope<TestEvent> envelope() {
            return new DomainEventEnvelope<>(
                    new TenantId(1L),
                    new UserId(2L),
                    new CorrelationId("corr-1"),
                    Instant.now(),
                    new TestEvent("TEST_EVENT"));
        }

        private static JdbcDataSource newDataSource() {
            JdbcDataSource dataSource = new JdbcDataSource();
            dataSource.setURL(
                    "jdbc:h2:mem:outbox-tx-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
            return dataSource;
        }
    }

    private record TestEvent(String eventType) implements DomainEvent {}
}
