package com.shiyu.ai.agent.implementation.event.publisher;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionCompletedEvent;
import com.shiyu.ai.agent.implementation.event.model.AgentExecutionStartedEvent;
import com.shiyu.ai.agent.implementation.event.model.AuditEvent;
import com.shiyu.ai.agent.implementation.event.publisher.EventPublisher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

import com.shiyu.ai.kernel.context.TenantId;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

/**
 * 验证事件发布器将领域事件委托给 Spring 发布器，并暴露执行生命周期的事件载荷。
 */
class EventPublisherCoverageTest {
    @Test
    void delegatesDomainEventsToSpringPublisher() {
        var spring = mock(ApplicationEventPublisher.class);
        var publisher = new EventPublisher(spring);
        var event =
                new AuditEvent(
                        new TenantId(1L), 2L, "x", "agent", "a1", null, null, "SUCCESS", null, 0);
        publisher.publish(event);
        verify(spring).publishEvent(event);
    }

    @Test
    void exposesExecutionLifecycleEventPayloads() {
        var started = new AgentExecutionStartedEvent("run", "agent", java.util.Map.of("q", "x"));
        assertEquals("AGENT_EXECUTION_STARTED", started.getEventType());
        assertEquals("run", started.getExecutionId());
        assertEquals("agent", started.getAgentId());
        assertEquals("x", started.getInput().get("q"));
        var completed =
                new AgentExecutionCompletedEvent("run", "agent", java.util.Map.of("ok", true), 12L);
        assertEquals("AGENT_EXECUTION_COMPLETED", completed.getEventType());
        assertEquals("run", completed.getExecutionId());
        assertEquals("agent", completed.getAgentId());
        assertEquals(true, completed.getOutput().get("ok"));
        assertEquals(12L, completed.getDurationMs());
    }
}
