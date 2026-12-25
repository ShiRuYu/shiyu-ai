package com.shiyu.ai.agent.implementation.event.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * 验证 Agent 领域事件实现 kernel {@code DomainEvent} 契约并暴露事件载荷；
 * 发布通道为 common-event 的 {@code DomainEventPublisher}，不在此重复验证。
 */
class AgentDomainEventsTest {

    @Test
    void exposesExecutionLifecycleEventPayloads() {
        var started = new AgentExecutionStartedEvent("run", "agent", java.util.Map.of("q", "x"));
        assertEquals("AGENT_EXECUTION_STARTED", started.eventType());
        assertEquals("run", started.getExecutionId());
        assertEquals("agent", started.getAgentId());
        assertEquals("x", started.getInput().get("q"));
        var completed =
                new AgentExecutionCompletedEvent("run", "agent", java.util.Map.of("ok", true), 12L);
        assertEquals("AGENT_EXECUTION_COMPLETED", completed.eventType());
        assertEquals("run", completed.getExecutionId());
        assertEquals("agent", completed.getAgentId());
        assertEquals(true, completed.getOutput().get("ok"));
        assertEquals(12L, completed.getDurationMs());
        var failed = new AgentExecutionFailedEvent("run", "agent", "AGENT_EXECUTION_FAILED");
        assertEquals("AGENT_EXECUTION_FAILED", failed.eventType());
        assertEquals("run", failed.getExecutionId());
        assertEquals("agent", failed.getAgentId());
        assertEquals("AGENT_EXECUTION_FAILED", failed.getErrorMessage());
    }

    @Test
    void exposesAuditEventPayloadWithoutAttribution() {
        var audit = new AuditEvent("create", "agent", "a1", "{}", "127.0.0.1", "SUCCESS", null, 3L);
        assertEquals("AUDIT", audit.eventType());
        assertEquals("create", audit.getAction());
        assertEquals("agent", audit.getTargetType());
        assertEquals("a1", audit.getTargetId());
        assertEquals("{}", audit.getDetail());
        assertEquals("127.0.0.1", audit.getIp());
        assertEquals("SUCCESS", audit.getResult());
        assertEquals(null, audit.getErrorMsg());
        assertEquals(3L, audit.getDurationMs());
    }
}
