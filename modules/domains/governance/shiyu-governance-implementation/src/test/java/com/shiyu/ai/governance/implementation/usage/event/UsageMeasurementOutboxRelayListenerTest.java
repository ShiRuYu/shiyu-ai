package com.shiyu.ai.governance.implementation.usage.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.shiyu.ai.common.event.outbox.OutboxRelayedEvent;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.governance.contract.UsageGovernance;
import com.shiyu.ai.governance.contract.UsageMeasurement;
import com.shiyu.ai.governance.contract.UsageSourceType;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 验证 JDBC outbox relay 用量事件消费端：relay 投递后消费者收到并落库，
 * 重复投递靠 {@code record()} 唯一约束只处理一次，Agent/Audit 事件跳过
 * （agent 域处理），未知类型抛错交 relay 重试/死信而不是被标记已发布
 * 静默丢失。
 */
class UsageMeasurementOutboxRelayListenerTest {

    private final UsageGovernance usage = mock(UsageGovernance.class);
    private final UsageMeasurementOutboxRelayListener listener =
            new UsageMeasurementOutboxRelayListener(usage);

    @Test
    void recordsUsageEventRelayedFromOutbox() {
        DomainEventEnvelope<UsageMeasurement> envelope = envelope();
        doAnswer(
                        invocation -> {
                            assertEquals(Optional.of(new TenantId(7L)), TenantScope.current());
                            return null;
                        })
                .when(usage)
                .record(any(), any());

        listener.onOutboxRelayed(relayed(envelope));

        ArgumentCaptor<ActorContext> actorCaptor = ArgumentCaptor.captor();
        ArgumentCaptor<DomainEventEnvelope<UsageMeasurement>> envelopeCaptor =
                ArgumentCaptor.captor();
        verify(usage).record(actorCaptor.capture(), envelopeCaptor.capture());
        assertEquals(new TenantId(7L), actorCaptor.getValue().tenantId());
        assertEquals(new UserId(11L), actorCaptor.getValue().userId());
        assertEquals(envelope.eventId(), envelopeCaptor.getValue().eventId());
        assertEquals(envelope.event(), envelopeCaptor.getValue().event());
    }

    @Test
    void duplicateRelayDeliveryIsProcessedOnce() {
        // 模拟 record() 底层唯一约束（租户、sourceType、sourceId）：
        // 同一用量事件重复到达只真正落库一次。
        Set<String> recordedKeys = new HashSet<>();
        AtomicInteger processed = new AtomicInteger();
        doAnswer(
                        invocation -> {
                            DomainEventEnvelope<UsageMeasurement> envelope =
                                    invocation.getArgument(1);
                            String key =
                                    envelope.tenantId().value()
                                            + ":"
                                            + envelope.event().sourceType()
                                            + ":"
                                            + envelope.event().sourceId();
                            if (recordedKeys.add(key)) {
                                processed.incrementAndGet();
                            }
                            return null;
                        })
                .when(usage)
                .record(any(), any());

        OutboxRelayedEvent relayed = relayed(envelope());
        listener.onOutboxRelayed(relayed);
        listener.onOutboxRelayed(relayed);

        verify(usage, times(2)).record(any(), any());
        assertEquals(1, processed.get());
    }

    @Test
    void skipsAgentAuditEventsHandledByAgentDomain() {
        for (String eventType :
                new String[] {
                    "AUDIT",
                    "AGENT_EXECUTION_STARTED",
                    "AGENT_EXECUTION_COMPLETED",
                    "AGENT_EXECUTION_FAILED"
                }) {
            listener.onOutboxRelayed(
                    new OutboxRelayedEvent(
                            "event-agent",
                            eventType,
                            new TenantId(7L),
                            new UserId(11L),
                            new CorrelationId("corr-agent"),
                            Instant.parse("2026-11-27T00:00:00Z"),
                            "{\"eventType\":\"" + eventType + "\",\"event\":{}}"));
        }

        verifyNoInteractions(usage);
    }

    @Test
    void unknownEventTypeFailsInsteadOfSilentlyDropping() {
        OutboxRelayedEvent relayed =
                new OutboxRelayedEvent(
                        "event-2",
                        "other.event",
                        new TenantId(7L),
                        new UserId(11L),
                        new CorrelationId("corr-2"),
                        Instant.parse("2026-11-27T00:00:00Z"),
                        """
                        {"eventId":"event-2","tenantId":{"value":7},"userId":{"value":11},
                         "correlationId":{"value":"corr-2"},"occurredAt":"2026-11-27T00:00:00Z",
                         "event":{"name":"something-else"},"eventType":"other.event"}""");

        assertThrows(IllegalStateException.class, () -> listener.onOutboxRelayed(relayed));
        verifyNoInteractions(usage);
    }

    @Test
    void recordFailurePropagatesToRelayForRetry() {
        doThrow(new IllegalStateException("db down")).when(usage).record(any(), any());

        assertThrows(
                IllegalStateException.class, () -> listener.onOutboxRelayed(relayed(envelope())));
    }

    private static OutboxRelayedEvent relayed(DomainEventEnvelope<UsageMeasurement> envelope) {
        return new OutboxRelayedEvent(
                envelope.eventId(),
                envelope.eventType(),
                envelope.tenantId(),
                envelope.userId(),
                envelope.correlationId(),
                envelope.occurredAt(),
                JSONUtils.toJsonString(envelope));
    }

    private static DomainEventEnvelope<UsageMeasurement> envelope() {
        UsageMeasurement measurement =
                new UsageMeasurement(
                        UsageSourceType.MODEL_INVOCATION,
                        "source-1",
                        10,
                        4,
                        BigDecimal.ZERO,
                        12,
                        Map.of("usageType", "LLM", "platform", "OPENAI", "model", "gpt"));
        return new DomainEventEnvelope<>(
                "event-1",
                new TenantId(7L),
                new UserId(11L),
                new CorrelationId("corr-1"),
                Instant.parse("2026-11-27T00:00:00Z"),
                measurement);
    }
}
