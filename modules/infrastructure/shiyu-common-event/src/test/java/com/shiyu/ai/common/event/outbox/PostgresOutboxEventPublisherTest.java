package com.shiyu.ai.common.event.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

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
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证 postgres-outbox relay 的认领、退避、死信终态与事务绑定。
 *
 * <p>说明：ApplicationEventPublisher 用 Mockito 桩，不依赖真实订阅者；H2 内存库提供真实的 outbox 表。
 */
@ExtendWith(MockitoExtension.class)
class PostgresOutboxEventPublisherTest {

    @Mock ApplicationEventPublisher applicationEvents;

    @AfterEach
    void clearTenantScope() {
        TenantScope.clear();
    }

    @Test
    void successfulRelayPublishesEventAndMarksPublished() {
        Fixture fixture = new Fixture();
        fixture.first.relayPending();

        ArgumentCaptor<OutboxRelayedEvent> captor =
                ArgumentCaptor.forClass(OutboxRelayedEvent.class);
        verify(applicationEvents, times(1)).publishEvent(captor.capture());
        OutboxRelayedEvent delivered = captor.getValue();
        assertThat(delivered.eventId()).isEqualTo(fixture.eventId);
        assertThat(delivered.eventType()).isEqualTo("TEST_EVENT");
        assertThat(delivered.tenantId().value()).isEqualTo(1L);
        assertThat(delivered.userId().value()).isEqualTo(2L);
        assertThat(delivered.correlationId().value()).isEqualTo("corr-1");
        assertThat(delivered.occurredAt()).isNotNull();
        assertThat(delivered.payload()).isEqualTo("{\"envelope\":true}");

        Map<String, Object> row = fixture.row();
        assertThat(row.get("PUBLISHED_AT")).isNotNull();
        assertThat(row.get("CLAIMED_UNTIL")).isNull();
        assertThat(row.get("CLAIMED_BY")).isNull();
    }

    @Test
    void secondInstanceSkipsRowClaimedByFirst() throws InterruptedException {
        Fixture fixture = new Fixture();
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Throwable> relayError = new AtomicReference<>();
        // 第一次投递阻塞在订阅者里：模拟第一台实例已认领但尚未投递完。
        doAnswer(
                        invocation -> {
                            started.countDown();
                            release.await(10, TimeUnit.SECONDS);
                            return null;
                        })
                .when(applicationEvents)
                .publishEvent(any(OutboxRelayedEvent.class));
        Thread relayThread =
                new Thread(
                        () -> {
                            try {
                                fixture.first.relayPending();
                            } catch (Throwable error) {
                                relayError.set(error);
                            }
                        });
        relayThread.start();
        assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();

        fixture.second.relayPending();

        verify(applicationEvents, times(1)).publishEvent(any(OutboxRelayedEvent.class));
        assertThat(((Number) fixture.row().get("ATTEMPTS")).intValue()).isEqualTo(1);

        release.countDown();
        relayThread.join(10_000);
        assertThat(relayError.get()).isNull();
        assertThat(fixture.row().get("PUBLISHED_AT")).isNotNull();
    }

    @Test
    void expiredLeaseCanBeReclaimed() {
        Fixture fixture = new Fixture();
        fixture.expireClaim();
        fixture.second.relayPending();

        verify(applicationEvents, times(1)).publishEvent(any(OutboxRelayedEvent.class));
        assertThat(((Number) fixture.row().get("ATTEMPTS")).intValue()).isEqualTo(1);
    }

    @Test
    void failedDeliveryBacksOffThenDeadLetters() {
        Fixture fixture = new Fixture();
        doThrow(new RuntimeException("listener down"))
                .when(applicationEvents)
                .publishEvent(any(OutboxRelayedEvent.class));
        // maxAttempts=2：投递失败 2 次后直接进死信终态（本 provider 没有第二条死信通道）。
        fixture.first.relayPending();
        Map<String, Object> row = fixture.row();
        assertThat(((Number) row.get("ATTEMPTS")).intValue()).isEqualTo(1);
        assertThat(row.get("NEXT_ATTEMPT_AT")).isNotNull();
        assertThat(row.get("PUBLISHED_AT")).isNull();
        // last_error 存类名+消息，不再只有类名。
        assertThat(row.get("LAST_ERROR")).isEqualTo("RuntimeException: listener down");

        // 未到重试时间：relay 不再投递。
        fixture.first.relayPending();
        verify(applicationEvents, times(1)).publishEvent(any(OutboxRelayedEvent.class));

        fixture.expireNextAttempt();
        fixture.first.relayPending();
        assertThat(((Number) fixture.row().get("ATTEMPTS")).intValue()).isEqualTo(2);
        assertThat(fixture.row().get("NEXT_ATTEMPT_AT")).isNotNull();

        // 第二次失败后次数耗尽，进死信终态（进终态的这次认领也会把 attempts + 1，与 Kafka 路一致）。
        fixture.expireNextAttempt();
        fixture.first.relayPending();
        row = fixture.row();
        assertThat(((Number) row.get("ATTEMPTS")).intValue()).isEqualTo(3);
        assertThat(row.get("DEAD_LETTERED_AT")).isNotNull();
        assertThat(row.get("PUBLISHED_AT")).isNull();
        // 进死信终态保留上一次失败根因，不被固定文案覆盖。
        assertThat(row.get("LAST_ERROR")).isEqualTo("RuntimeException: listener down");

        // 终态行不再参与 relay。
        fixture.first.relayPending();
        verify(applicationEvents, times(2)).publishEvent(any(OutboxRelayedEvent.class));
    }

    @Test
    void publishInsideTransactionDefersRelayUntilCommit() {
        Fixture fixture = new Fixture(false);
        TransactionTemplate transactions =
                new TransactionTemplate(new DataSourceTransactionManager(fixture.dataSource));
        TenantScope.set(new TenantId(1L));
        try {
            transactions.execute(
                    status -> {
                        fixture.first.publish(fixture.envelope());
                        // 事务未提交：relay 必须还没发生。
                        verify(applicationEvents, never())
                                .publishEvent(any(OutboxRelayedEvent.class));
                        return null;
                    });
        } finally {
            TenantScope.clear();
        }

        // 提交后 afterCommit 触发 relay，事件发出、行标记已发布。
        verify(applicationEvents, times(1)).publishEvent(any(OutboxRelayedEvent.class));
        assertThat(fixture.publishedCount()).isEqualTo(1);
    }

    @Test
    void publishInsideRolledBackTransactionSendsNothingAndLeavesNoRow() {
        Fixture fixture = new Fixture(false);
        TransactionTemplate transactions =
                new TransactionTemplate(new DataSourceTransactionManager(fixture.dataSource));
        TenantScope.set(new TenantId(1L));
        try {
            transactions.execute(
                    status -> {
                        fixture.first.publish(fixture.envelope());
                        status.setRollbackOnly();
                        return null;
                    });
        } finally {
            TenantScope.clear();
        }

        assertThat(fixture.count()).isEqualTo(0);
        verify(applicationEvents, never()).publishEvent(any(OutboxRelayedEvent.class));
    }

    /** 两个共享同一张 outbox 表的 relay 实例，模拟多实例部署。 */
    private class Fixture {
        final JdbcDataSource dataSource = newDataSource();
        final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        final EventInfrastructureProperties properties = properties();
        final PostgresOutboxEventPublisher first =
                new PostgresOutboxEventPublisher(jdbc, properties, applicationEvents);
        final PostgresOutboxEventPublisher second =
                new PostgresOutboxEventPublisher(jdbc, properties, applicationEvents);
        final String eventId = UUID.randomUUID().toString();

        Fixture() {
            this(true);
        }

        /**
         * 构造 Postgres outbox 测试夹具：建表并按需预置一行待 relay 记录。
         *
         * @param seedRow 为 true 时直接插一行待 relay 的记录（relay 行为测试用）；事务测试用 false，
         *     只测 publish() 自己写的那一行。
         */
        Fixture(boolean seedRow) {
            // 构造器建表；按需插一行待 relay 的记录。
            if (seedRow) {
                jdbc.update(
                        "INSERT INTO shiyu_event_outbox (event_id, event_type, tenant_id, user_id,"
                                + " correlation_id, occurred_at, payload, created_at, published_at,"
                                + " attempts) VALUES (?, 'TEST_EVENT', 1, 2, 'corr-1',"
                                + " CURRENT_TIMESTAMP, '{\"envelope\":true}', CURRENT_TIMESTAMP,"
                                + " NULL, 0)",
                        eventId);
            }
        }

        Map<String, Object> row() {
            return jdbc.queryForMap(
                    "SELECT * FROM shiyu_event_outbox WHERE event_id = ?", eventId);
        }

        int count() {
            return jdbc.queryForObject("SELECT COUNT(*) FROM shiyu_event_outbox", Integer.class);
        }

        int publishedCount() {
            return jdbc.queryForObject(
                    "SELECT COUNT(*) FROM shiyu_event_outbox WHERE published_at IS NOT NULL",
                    Integer.class);
        }

        void expireClaim() {
            jdbc.update(
                    "UPDATE shiyu_event_outbox SET claimed_by = 'other', claimed_until = ?"
                            + " WHERE event_id = ?",
                    Timestamp.from(Instant.now().minusSeconds(60)),
                    eventId);
        }

        void expireNextAttempt() {
            jdbc.update(
                    "UPDATE shiyu_event_outbox SET next_attempt_at = ? WHERE event_id = ?",
                    Timestamp.from(Instant.now().minusSeconds(60)),
                    eventId);
        }

        DomainEventEnvelope<TestEvent> envelope() {
            return new DomainEventEnvelope<>(
                    new TenantId(1L),
                    new UserId(2L),
                    new CorrelationId("corr-1"),
                    Instant.now(),
                    new TestEvent("TEST_EVENT"));
        }

        private JdbcDataSource newDataSource() {
            JdbcDataSource dataSource = new JdbcDataSource();
            dataSource.setURL(
                    "jdbc:h2:mem:outbox-pg-relay-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
            return dataSource;
        }

        private EventInfrastructureProperties properties() {
            EventInfrastructureProperties properties = new EventInfrastructureProperties();
            properties.setMaxAttempts(2);
            properties.setDeadLetterMaxAttempts(1);
            properties.setRelayLeaseSeconds(60);
            properties.setRelayBackoffBaseSeconds(5);
            properties.setRelayBackoffMaxSeconds(300);
            properties.setRelayBatchSize(100);
            return properties;
        }
    }

    private record TestEvent(String eventType) implements DomainEvent {}
}
