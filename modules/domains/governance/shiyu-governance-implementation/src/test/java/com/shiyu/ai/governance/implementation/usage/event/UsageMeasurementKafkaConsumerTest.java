package com.shiyu.ai.governance.implementation.usage.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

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

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * 验证用量 Kafka 消费者：记录用量事件载荷、跳过明确的非用量事件、残缺用量消息抛错进重试/死信。
 */
class UsageMeasurementKafkaConsumerTest {

    private final UsageGovernance usage = mock(UsageGovernance.class);
    private final UsageMeasurementKafkaConsumer consumer =
            new UsageMeasurementKafkaConsumer(usage);

    @Test
    void recordsUsageEventFromKafkaPayload() {
        DomainEventEnvelope<UsageMeasurement> envelope = envelope();
        String payload = JSONUtils.toJsonString(envelope);
        doAnswer(
                        invocation -> {
                            assertEquals(Optional.of(new TenantId(7L)), TenantScope.current());
                            return null;
                        })
                .when(usage)
                .record(any(), any());

        consumer.onUsageEvent(record(payload));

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
    void skipsNonUsageEvents() {
        String payload =
                """
                {"eventId":"e-1","tenantId":{"value":7},"userId":{"value":11},
                 "correlationId":{"value":"c-1"},"occurredAt":"2026-11-27T00:00:00Z",
                 "event":{"name":"something-else"},"eventType":"other.event"}""";

        consumer.onUsageEvent(record(payload));

        verifyNoInteractions(usage);
    }

    @Test
    void malformedUsagePayloadThrowsForRetryAndDeadLetter() {
        String payload = "{\"eventId\":\"e-1\",\"event\":{\"sourceType\":\"MODEL_INVOCATION\"}}";

        assertThrows(IllegalStateException.class, () -> consumer.onUsageEvent(record(payload)));

        verifyNoInteractions(usage);
    }

    private static ConsumerRecord<String, String> record(String payload) {
        return new ConsumerRecord<>("shiyu.domain-events.v1", 0, 0L, "7", payload);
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
