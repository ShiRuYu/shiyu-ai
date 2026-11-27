package com.shiyu.ai.governance.implementation.usage.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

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
import java.util.Map;
import java.util.Optional;

/**
 * 验证 用量 事件 进程内消费端 相关功能、边界条件、异常路径和协作行为。
 */
class UsageMeasurementEventListenerTest {

    private final UsageGovernance usage = mock(UsageGovernance.class);
    private final UsageMeasurementEventListener listener = new UsageMeasurementEventListener(usage);

    @Test
    void recordsEnvelopeWithinTenantScope() {
        DomainEventEnvelope<UsageMeasurement> envelope = envelope();
        doAnswer(
                        invocation -> {
                            assertEquals(Optional.of(new TenantId(7L)), TenantScope.current());
                            return null;
                        })
                .when(usage)
                .record(any(), any());

        listener.onUsageMeasured(envelope);

        ArgumentCaptor<ActorContext> actorCaptor = ArgumentCaptor.captor();
        ArgumentCaptor<DomainEventEnvelope<UsageMeasurement>> envelopeCaptor =
                ArgumentCaptor.captor();
        verify(usage).record(actorCaptor.capture(), envelopeCaptor.capture());
        assertEquals(new TenantId(7L), actorCaptor.getValue().tenantId());
        assertEquals(new UserId(11L), actorCaptor.getValue().userId());
        assertEquals(envelope, envelopeCaptor.getValue());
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
                new TenantId(7L),
                new UserId(11L),
                new CorrelationId("corr-1"),
                Instant.now(),
                measurement);
    }
}
