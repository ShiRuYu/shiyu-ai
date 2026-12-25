package com.shiyu.ai.common.event.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * 验证 Kafka Outbox relay 的认领、退避、死信终态与事务绑定。
 *
 * <p>说明：KafkaTemplate 用 Mockito 桩，不依赖真实 broker；H2 内存库提供真实的 outbox 表。
 */
@ExtendWith(MockitoExtension.class)
class KafkaOutboxEventPublisherTest {

    private static final String MAIN_TOPIC = "shiyu.domain-events.v1";
    private static final String DEAD_LETTER_TOPIC = "shiyu.domain-events.v1.dlq";

    @Mock KafkaTemplate<String, String> kafka;

    @AfterEach
    void clearTenantScope() {
        TenantScope.clear();
    }

    @Test
    void secondInstanceSkipsRowClaimedByFirst() {
        Fixture fixture = new Fixture();
        // send 永不完成：模拟第一台实例已认领但尚未投递完。
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(new CompletableFuture<>());
        fixture.first.relayPending();

        Map<String, Object> row = fixture.row();
        assertThat(((Number) row.get("ATTEMPTS")).intValue()).isEqualTo(1);
        assertThat(row.get("CLAIMED_UNTIL")).isNotNull();
        assertThat(row.get("PUBLISHED_AT")).isNull();

        fixture.second.relayPending();

        verify(kafka, times(1)).send(anyString(), anyString(), anyString());
        assertThat(((Number) fixture.row().get("ATTEMPTS")).intValue()).isEqualTo(1);
    }

    @Test
    void expiredLeaseCanBeReclaimed() {
        Fixture fixture = new Fixture();
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(new CompletableFuture<>());
        fixture.first.relayPending();
        verify(kafka, times(1)).send(anyString(), anyString(), anyString());

        // 租约过期后第二台实例可以重认领并重新投递。
        fixture.expireClaim();
        fixture.second.relayPending();

        verify(kafka, times(2)).send(anyString(), anyString(), anyString());
        assertThat(((Number) fixture.row().get("ATTEMPTS")).intValue()).isEqualTo(2);
    }

    @Test
    void successfulSendMarksPublishedAndClearsClaim() {
        Fixture fixture = new Fixture();
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));
        fixture.first.relayPending();

        Map<String, Object> row = fixture.row();
        assertThat(row.get("PUBLISHED_AT")).isNotNull();
        assertThat(row.get("CLAIMED_UNTIL")).isNull();
        assertThat(row.get("CLAIMED_BY")).isNull();
        verify(kafka, times(1)).send(eq(MAIN_TOPIC), eq("1"), anyString());
    }

    @Test
    void failedSendBacksOffThenDeadLetters() {
        Fixture fixture = new Fixture();
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(failedFuture());
        // maxAttempts=2，deadLetterMaxAttempts=1：主 topic 失败 2 次后改投死信，死信失败 1 次即进终态。
        fixture.first.relayPending();
        Map<String, Object> row = fixture.row();
        assertThat(((Number) row.get("ATTEMPTS")).intValue()).isEqualTo(1);
        assertThat(row.get("NEXT_ATTEMPT_AT")).isNotNull();
        assertThat(row.get("PUBLISHED_AT")).isNull();
        // last_error 存解包后的类名+消息，不再只有包装类名。
        assertThat(row.get("LAST_ERROR")).isEqualTo("RuntimeException: broker down");

        // 未到重试时间：relay 不再投递。
        fixture.first.relayPending();
        verify(kafka, times(1)).send(eq(MAIN_TOPIC), anyString(), anyString());

        fixture.expireNextAttempt();
        fixture.first.relayPending();
        assertThat(((Number) fixture.row().get("ATTEMPTS")).intValue()).isEqualTo(2);
        assertThat(fixture.row().get("NEXT_ATTEMPT_AT")).isNotNull();

        // 第二次失败后进入死信分支；死信投递失败即耗尽重试，进死信终态。
        fixture.expireNextAttempt();
        fixture.first.relayPending();
        row = fixture.row();
        assertThat(((Number) row.get("ATTEMPTS")).intValue()).isEqualTo(3);
        assertThat(row.get("DEAD_LETTERED_AT")).isNotNull();
        assertThat(row.get("PUBLISHED_AT")).isNull();

        // 终态行不再参与 relay。
        fixture.first.relayPending();
        verify(kafka, times(2)).send(eq(MAIN_TOPIC), anyString(), anyString());
        verify(kafka, times(1)).send(eq(DEAD_LETTER_TOPIC), anyString(), anyString());
    }

    @Test
    void deadLetterSendSuccessMarksDeadLettered() {
        Fixture fixture = new Fixture();
        fixture.properties.setMaxAttempts(1);
        when(kafka.send(eq(MAIN_TOPIC), anyString(), anyString())).thenReturn(failedFuture());
        when(kafka.send(eq(DEAD_LETTER_TOPIC), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));

        fixture.first.relayPending();
        assertThat(fixture.row().get("DEAD_LETTERED_AT")).isNull();
        fixture.expireNextAttempt();
        fixture.first.relayPending();

        Map<String, Object> row = fixture.row();
        assertThat(row.get("DEAD_LETTERED_AT")).isNotNull();
        assertThat(row.get("PUBLISHED_AT")).isNull();
        // 死信投递成功进终态后仍保留主 topic 失败的根因摘要。
        assertThat(row.get("LAST_ERROR")).isEqualTo("RuntimeException: broker down");
        verify(kafka, times(1)).send(eq(DEAD_LETTER_TOPIC), anyString(), anyString());
    }

    @Test
    void publishInsideTransactionDefersRelayUntilCommit() {
        Fixture fixture = new Fixture(false);
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));
        TransactionTemplate transactions =
                new TransactionTemplate(new DataSourceTransactionManager(fixture.dataSource));
        TenantScope.set(new TenantId(1L));
        try {
            transactions.execute(
                    status -> {
                        fixture.first.publish(fixture.envelope());
                        // 事务未提交：relay 必须还没发生。
                        verify(kafka, never()).send(anyString(), anyString(), anyString());
                        return null;
                    });
        } finally {
            TenantScope.clear();
        }

        // 提交后 afterCommit 触发 relay，事件发出、行标记已发布。
        verify(kafka, times(1)).send(eq(MAIN_TOPIC), eq("1"), anyString());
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
        verify(kafka, never()).send(anyString(), anyString(), anyString());
    }

    private static CompletableFuture<SendResult<String, String>> failedFuture() {
        // 模拟 Kafka 异步失败的包装形态，验证落库前解包到根因。
        return CompletableFuture.failedFuture(
                new CompletionException(new RuntimeException("broker down")));
    }

    /** 两个共享同一张 outbox 表的 relay 实例，模拟多实例部署。 */
    private class Fixture {
        final JdbcDataSource dataSource = newDataSource();
        final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        final EventInfrastructureProperties properties = properties();
        final KafkaOutboxEventPublisher first =
                new KafkaOutboxEventPublisher(jdbc, properties, kafka);
        final KafkaOutboxEventPublisher second =
                new KafkaOutboxEventPublisher(jdbc, properties, kafka);
        final String eventId = UUID.randomUUID().toString();

        Fixture() {
            this(true);
        }

        /**
         * 构造 Kafka outbox 测试夹具：建表并按需预置一行待 relay 记录。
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
                                + " CURRENT_TIMESTAMP, '{\"payload\":1}', CURRENT_TIMESTAMP, NULL, 0)",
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
                    "UPDATE shiyu_event_outbox SET claimed_until = ? WHERE event_id = ?",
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
                    "jdbc:h2:mem:outbox-relay-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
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
