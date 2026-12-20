package com.shiyu.ai.composition.integration.governance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.shiyu.ai.common.event.api.DomainEventPublisher;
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
 * 验证用量事件监听器：模型与 embedding 事件须有完整 actor 归属才发布、在租户范围内经事件发布器投递、属于生成运行的模型事件跳过。
 *
 * <p>用量事件统一经 {@code DomainEventPublisher} 投递，不再直调
 * {@code usageGovernance.record()}；postgres-outbox 下由 outbox relay
 * 投递到 governance 的 relay 监听器消费，与其他 provider 等价。
 */
class UsageEventListenerTest {

    private final DomainEventPublisher publisher = mock(DomainEventPublisher.class);
    private final UsageEventListener listener = new UsageEventListener(publisher);

    @Test
    void rejectsModelEventsWithoutCompleteActorAttribution() {
        listener.onModelCall(
                new ModelCallEvent("OPENAI", "gpt", 10, 4, 12, null, new TenantId(7L), null));

        verifyNoInteractions(publisher);
    }

    @Test
    void publishesModelEventsWithTenantAndUserAttribution() {
        ModelCallEvent event =
                new ModelCallEvent(
                        "OPENAI", "gpt", 10, 4, 12, null, new TenantId(7L), new UserId(11L));
        listener.onModelCall(event);

        ArgumentCaptor<DomainEventEnvelope<UsageMeasurement>> captor = ArgumentCaptor.captor();
        verify(publisher).publish(captor.capture());
        assertEquals(event.getSourceId(), captor.getValue().event().sourceId());
        assertEquals(event.getCorrelationId(), captor.getValue().correlationId());
        assertEquals(new TenantId(7L), captor.getValue().tenantId());
        assertEquals(new UserId(11L), captor.getValue().userId());
    }

    @Test
    void publishesWithinTenantScope() {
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
        EmbeddingCallEvent event =
                new EmbeddingCallEvent("embedding", 20, 5, 1, 8, new TenantId(7L), new UserId(11L));
        listener.onEmbeddingCall(event);

        ArgumentCaptor<DomainEventEnvelope<UsageMeasurement>> captor = ArgumentCaptor.captor();
        verify(publisher).publish(captor.capture());
        assertEquals(event.getSourceId(), captor.getValue().event().sourceId());
        assertEquals("KNOWLEDGE_INDEXING", captor.getValue().event().sourceType().name());
    }

    @Test
    void rejectsEmbeddingEventsWithoutCompleteActorAttribution() {
        listener.onEmbeddingCall(
                new EmbeddingCallEvent("embedding", 20, 5, 1, 8, new TenantId(7L), null));

        verifyNoInteractions(publisher);
    }

    @Test
    void skipsModelEventsBelongingToGenerationRuns() {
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

        verifyNoInteractions(publisher);
    }

    @Test
    void publishesThroughEventPublisherWithoutDirectRecord() {
        // postgres-outbox 下同样走 publisher 写 outbox 行，由 relay 投递消费，
        // 不再直调 record() 绕过 outbox。
        ModelCallEvent event =
                new ModelCallEvent(
                        "OPENAI", "gpt", 10, 4, 12, null, new TenantId(7L), new UserId(11L));
        listener.onModelCall(event);

        ArgumentCaptor<DomainEventEnvelope<UsageMeasurement>> captor = ArgumentCaptor.captor();
        verify(publisher).publish(captor.capture());
        assertEquals(event.getSourceId(), captor.getValue().event().sourceId());
    }
}
