package com.shiyu.ai.agent.implementation.event.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.shiyu.ai.agent.implementation.domain.model.AuditLogBO;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionStartedEvent;
import com.shiyu.ai.agent.implementation.event.model.AuditEvent;
import com.shiyu.ai.agent.implementation.port.repository.AuditLogRepository;
import com.shiyu.ai.common.event.outbox.OutboxRelayedEvent;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.kernel.event.DomainEvent;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * 验证 JDBC outbox relay 的 Agent/Audit 消费端：审计事件 relay 后同步落库、
 * 执行事件 relay 后被处理、用量事件跳过（governance 处理）、未知类型与落库
 * 失败抛回 relay 重试/死信而不是被标记已发布静默丢失。
 */
class AgentAuditOutboxRelayListenerTest {

    private final AuditLogRepository auditLogRepository = mock(AuditLogRepository.class);
    private final AgentAuditOutboxRelayListener listener =
            new AgentAuditOutboxRelayListener(
                    new AgentAuditEventDispatcher(
                            new AgentEventListener(),
                            new AuditEventListener(auditLogRepository)));

    @Test
    void insertsAuditLogRelayedFromOutbox() {
        doAnswer(
                        invocation -> {
                            assertEquals(Optional.of(new TenantId(7L)), TenantScope.current());
                            return null;
                        })
                .when(auditLogRepository)
                .insert(any(), any());

        listener.onOutboxRelayed(
                relayed(
                        envelope(
                                new AuditEvent(
                                        "create",
                                        "agent",
                                        "a1",
                                        "{}",
                                        "127.0.0.1",
                                        "SUCCESS",
                                        null,
                                        3L))));

        ArgumentCaptor<AuditLogBO> recordCaptor = ArgumentCaptor.captor();
        verify(auditLogRepository).insert(eq(new TenantId(7L)), recordCaptor.capture());
        AuditLogBO record = recordCaptor.getValue();
        assertEquals(7L, record.getTenantId());
        assertEquals(11L, record.getUserId());
        assertEquals("create", record.getAction());
        assertEquals("agent", record.getTargetType());
        assertEquals("a1", record.getTargetId());
        assertEquals("SUCCESS", record.getResult());
        assertEquals(3L, record.getDurationMs());
    }

    @Test
    void handlesExecutionEventRelayedFromOutbox() {
        listener.onOutboxRelayed(
                relayed(envelope(new AgentExecutionStartedEvent("run-1", "agent-1", Map.of()))));

        verifyNoInteractions(auditLogRepository);
    }

    @Test
    void skipsUsageEventRelayedFromOutbox() {
        OutboxRelayedEvent relayed =
                new OutboxRelayedEvent(
                        "event-usage",
                        "governance.usage.measured",
                        new TenantId(7L),
                        new UserId(11L),
                        new CorrelationId("corr-usage"),
                        Instant.parse("2026-11-27T00:00:00Z"),
                        "{\"eventType\":\"governance.usage.measured\",\"event\":{}}");

        listener.onOutboxRelayed(relayed);

        verifyNoInteractions(auditLogRepository);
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
                        "{\"eventType\":\"other.event\",\"event\":{}}");

        assertThrows(IllegalStateException.class, () -> listener.onOutboxRelayed(relayed));
        verifyNoInteractions(auditLogRepository);
    }

    @Test
    void auditInsertFailurePropagatesToRelayForRetry() {
        doThrow(new IllegalStateException("db down"))
                .when(auditLogRepository)
                .insert(any(), any());

        assertThrows(
                IllegalStateException.class,
                () ->
                        listener.onOutboxRelayed(
                                relayed(
                                        envelope(
                                                new AuditEvent(
                                                        "create",
                                                        "agent",
                                                        "a1",
                                                        null,
                                                        null,
                                                        "SUCCESS",
                                                        null,
                                                        0L)))));
    }

    private static <E extends DomainEvent> DomainEventEnvelope<E> envelope(E event) {
        return new DomainEventEnvelope<>(
                "event-1",
                new TenantId(7L),
                new UserId(11L),
                new CorrelationId("corr-1"),
                Instant.parse("2026-11-27T00:00:00Z"),
                event);
    }

    /** 模拟 relay 投递：行字段取自信封，payload 为注入 eventType 的信封 JSON。 */
    private static OutboxRelayedEvent relayed(DomainEventEnvelope<?> envelope) {
        ObjectNode root =
                (ObjectNode)
                        JSONUtils.getObjectMapper().readTree(JSONUtils.toJsonString(envelope));
        root.put("eventType", envelope.eventType());
        return new OutboxRelayedEvent(
                envelope.eventId(),
                envelope.eventType(),
                envelope.tenantId(),
                envelope.userId(),
                envelope.correlationId(),
                envelope.occurredAt(),
                JSONUtils.getObjectMapper().writeValueAsString(root));
    }
}
