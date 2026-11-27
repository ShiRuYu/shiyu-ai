package com.shiyu.ai.composition.integration.governance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.common.event.config.EventInfrastructureProperties;
import com.shiyu.ai.governance.contract.UsageGovernance;
import com.shiyu.ai.governance.contract.UsageMeasurement;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;
import com.shiyu.ai.model.implementation.domain.event.EmbeddingCallEvent;
import com.shiyu.ai.model.implementation.domain.event.ModelCallEvent;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 验证 用量 事件 Listener 相关功能、边界条件、异常路径和协作行为。
 *
 * <p>用量事件默认经 {@code DomainEventPublisher} 投递，不再直调
 * {@code usageGovernance.record()}；只有 provider 为 postgres-outbox 时
 * （该 provider 没有 relay，投递后无人消费）才直调兜底。
 */
class UsageEventListenerTest {

    private final UsageGovernance usage = mock(UsageGovernance.class);
    private final DomainEventPublisher publisher = mock(DomainEventPublisher.class);
    private final EventInfrastructureProperties properties =
            mock(EventInfrastructureProperties.class);
    private final UsageEventListener listener =
            new UsageEventListener(usage, publisher, properties);

    @Test
    void rejectsModelEventsWithoutCompleteActorAttribution() {
        when(properties.normalizedProvider()).thenReturn("in-process");
        listener.onModelCall(
                new ModelCallEvent("OPENAI", "gpt", 10, 4, 12, null, new TenantId(7L), null));

        verifyNoInteractions(usage);
        verifyNoInteractions(publisher);
    }

    @Test
    void publishesModelEventsWithTenantAndUserAttribution() {
        when(properties.normalizedProvider()).thenReturn("in-process");
        ModelCallEvent event =
                new ModelCallEvent(
                        "OPENAI", "gpt", 10, 4, 12, null, new TenantId(7L), new UserId(11L));
        listener.onModelCall(event);

        ArgumentCaptor<DomainEventEnvelope<UsageMeasurement>> captor = ArgumentCaptor.captor();
        verify(publisher).publish(captor.capture());
        verifyNoInteractions(usage);
        assertEquals(event.getSourceId(), captor.getValue().event().sourceId());
        assertEquals(event.getCorrelationId(), captor.getValue().correlationId());
        assertEquals(new TenantId(7L), captor.getValue().tenantId());
        assertEquals(new UserId(11L), captor.getValue().userId());
    }

    @Test
    void publishesWithinTenantScope() {
        when(properties.normalizedProvider()).thenReturn("kafka");
        org.mockito.Mockito.doAnswer(
                        invocation -> {
                            assertEquals(
                                    java.util.Optional.of(new TenantId(7L)),
                                    TenantScope.current());
                            return null;
                        })
                .when(publisher)
                .publish(any());
        ModelCallEvent event =
                new ModelCallEvent(
                        "OPENAI", "gpt", 10, 4, 12, null, new TenantId(7L), new UserId(11L));
        listener.onModelCall(event);

        ArgumentCaptor<DomainEventEnvelope<UsageMeasurement>> captor = ArgumentCaptor.captor();
        verify(publisher).publish(captor.capture());
        assertEquals(event.getSourceId(), captor.getValue().event().sourceId());
    }

    @Test
    void publishesEmbeddingEventsWithTenantAndUserAttribution() {
        when(properties.normalizedProvider()).thenReturn("in-process");
        EmbeddingCallEvent event =
                new EmbeddingCallEvent("embedding", 20, 5, 1, 8, new TenantId(7L), new UserId(11L));
        listener.onEmbeddingCall(event);

        ArgumentCaptor<DomainEventEnvelope<UsageMeasurement>> captor = ArgumentCaptor.captor();
        verify(publisher).publish(captor.capture());
        verifyNoInteractions(usage);
        assertEquals(event.getSourceId(), captor.getValue().event().sourceId());
        assertEquals("KNOWLEDGE_INDEXING", captor.getValue().event().sourceType().name());
    }

    @Test
    void rejectsEmbeddingEventsWithoutCompleteActorAttribution() {
        when(properties.normalizedProvider()).thenReturn("in-process");
        listener.onEmbeddingCall(
                new EmbeddingCallEvent("embedding", 20, 5, 1, 8, new TenantId(7L), null));

        verifyNoInteractions(usage);
        verifyNoInteractions(publisher);
    }

    @Test
    void skipsModelEventsBelongingToGenerationRuns() {
        when(properties.normalizedProvider()).thenReturn("in-process");
        listener.onModelCall(
                new ModelCallEvent(
                        "OPENAI",
                        "gpt",
                        10,
                        4,
                        12,
                        "run-1",
                        new TenantId(7L),
                        new UserId(11L)));

        verifyNoInteractions(usage);
        verifyNoInteractions(publisher);
    }

    @Test
    void recordsDirectlyWhenProviderIsPostgresOutbox() {
        when(properties.normalizedProvider()).thenReturn("postgres-outbox");
        ModelCallEvent event =
                new ModelCallEvent(
                        "OPENAI", "gpt", 10, 4, 12, null, new TenantId(7L), new UserId(11L));
        listener.onModelCall(event);

        ArgumentCaptor<DomainEventEnvelope<UsageMeasurement>> captor = ArgumentCaptor.captor();
        verify(usage).record(any(), captor.capture());
        verifyNoInteractions(publisher);
        assertEquals(event.getSourceId(), captor.getValue().event().sourceId());
    }
}
