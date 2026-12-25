package com.shiyu.ai.governance.implementation.usage.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.governance.contract.UsageMeasurement;
import com.shiyu.ai.governance.contract.UsageSourceType;
import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

/**
 * 验证 Kafka 用量事件载荷的往返解析：投递侧用 {@code JSONUtils} 写出的信封 JSON
 * 必须能原样解析回来（字段、租户、时间、金额都一致），这是 kafka 路径能落库的前提。
 */
class UsageEventPayloadTest {

    @Test
    void roundTripsEnvelopeWrittenByOutbox() {
        DomainEventEnvelope<UsageMeasurement> envelope = envelope();

        String payload = JSONUtils.toJsonString(envelope);

        DomainEventEnvelope<UsageMeasurement> parsed = UsageEventPayload.parse(payload);

        assertEquals(envelope.eventId(), parsed.eventId());
        assertEquals(envelope.tenantId(), parsed.tenantId());
        assertEquals(envelope.userId(), parsed.userId());
        assertEquals(envelope.correlationId(), parsed.correlationId());
        assertEquals(envelope.occurredAt(), parsed.occurredAt());
        assertEquals(envelope.eventType(), parsed.eventType());
        assertEquals(envelope.event(), parsed.event());
    }

    @Test
    void roundTripsNullCost() {
        UsageMeasurement measurement =
                new UsageMeasurement(
                        UsageSourceType.KNOWLEDGE_INDEXING,
                        "source-2",
                        20,
                        0,
                        null,
                        8,
                        Map.of("usageType", "EMBEDDING", "model", "embedding"));
        DomainEventEnvelope<UsageMeasurement> envelope =
                new DomainEventEnvelope<>(
                        new TenantId(7L),
                        new UserId(11L),
                        CorrelationId.random(),
                        Instant.now(),
                        measurement);

        DomainEventEnvelope<UsageMeasurement> parsed =
                UsageEventPayload.parse(JSONUtils.toJsonString(envelope));

        assertEquals(envelope.event(), parsed.event());
    }

    @Test
    void skipsNonUsageEvents() {
        String payload =
                """
                {"eventId":"e-1","tenantId":{"value":7},"userId":{"value":11},
                 "correlationId":{"value":"c-1"},"occurredAt":"2026-11-27T00:00:00Z",
                 "event":{"name":"something-else"},"eventType":"other.event"}""";

        assertNull(UsageEventPayload.parse(payload));
    }

    @Test
    void legacyAgentAuditPayloadWithoutEventTypeIsSkipped() {
        String auditPayload =
                """
                {"eventId":"e-1","tenantId":{"value":7},"userId":{"value":11},
                 "correlationId":{"value":"c-1"},"occurredAt":"2026-11-27T00:00:00Z",
                 "event":{"action":"create","targetType":"agent","targetId":"a1",
                 "result":"SUCCESS","durationMs":3}}""";
        String executionPayload =
                """
                {"eventId":"e-2","tenantId":{"value":7},"userId":{"value":11},
                 "correlationId":{"value":"c-2"},"occurredAt":"2026-11-27T00:00:00Z",
                 "event":{"executionId":"run-1","agentId":"agent-1","input":{}}}""";

        assertNull(UsageEventPayload.parse(auditPayload));
        assertNull(UsageEventPayload.parse(executionPayload));
    }

    @Test
    void payloadWithoutEventTypeOrUsageShapeThrowsInsteadOfBeingSkipped() {
        String payload =
                """
                {"eventId":"e-1","tenantId":{"value":7},"userId":{"value":11},
                 "correlationId":{"value":"c-1"},"occurredAt":"2026-11-27T00:00:00Z",
                 "event":{"foo":"bar"}}""";

        assertThrows(IllegalStateException.class, () -> UsageEventPayload.parse(payload));
    }

    @Test
    void partialUsageShapeThrowsInsteadOfBeingSkipped() {
        String missingSourceId =
                """
                {"eventId":"e-1","event":{"sourceType":"MODEL_INVOCATION"}}""";
        String declaredUsageMissingSourceType =
                """
                {"eventId":"e-2","eventType":"governance.usage.measured",
                 "event":{"sourceId":"s-1"}}""";

        assertThrows(
                IllegalStateException.class, () -> UsageEventPayload.parse(missingSourceId));
        assertThrows(
                IllegalStateException.class,
                () -> UsageEventPayload.parse(declaredUsageMissingSourceType));
    }

    @Test
    void blankPayloadThrowsInsteadOfBeingSkipped() {
        assertThrows(IllegalStateException.class, () -> UsageEventPayload.parse(null));
        assertThrows(IllegalStateException.class, () -> UsageEventPayload.parse("  "));
    }

    @Test
    void malformedUsageShapedPayloadThrowsInsteadOfBeingSkipped() {
        String payload =
                """
                {"eventId":"e-1","tenantId":{"value":7},"userId":{"value":11},
                 "correlationId":{"value":"c-1"},"occurredAt":"2026-11-27T00:00:00Z",
                 "event":{"sourceType":"MODEL_INVOCATION","sourceId":"s-1",
                 "inputTokens":"not-a-number","outputTokens":0,"cost":null,
                 "latencyMs":1,"attributes":{}}}""";

        assertThrows(RuntimeException.class, () -> UsageEventPayload.parse(payload));
    }

    private static DomainEventEnvelope<UsageMeasurement> envelope() {
        UsageMeasurement measurement =
                new UsageMeasurement(
                        UsageSourceType.MODEL_INVOCATION,
                        "source-1",
                        10,
                        4,
                        new BigDecimal("1.50"),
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
