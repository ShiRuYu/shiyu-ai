package com.shiyu.ai.composition.integration.governance;

import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.governance.contract.UsageMeasurement;
import com.shiyu.ai.governance.contract.UsageSourceType;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;
import com.shiyu.ai.model.implementation.domain.event.EmbeddingCallEvent;
import com.shiyu.ai.model.implementation.domain.event.ModelCallEvent;

import lombok.extern.slf4j.Slf4j;

import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

/**
 * 模型与向量化用量事件的组合层监听器：把事件组装成用量信封后经领域事件发布器投递落库。
 *
 * <p>用量事件不再直调 {@code usageGovernance.record()}，而是经 {@link DomainEventPublisher}
 * 投递：in-process 下由 governance 的 {@code UsageMeasurementEventListener} 在进程内接收并
 * 落库；kafka 下先写 outbox 行、relay 投递到 Kafka，再由 governance 的
 * {@code UsageMeasurementKafkaConsumer} 消费落库；postgres-outbox 下写 outbox 行、relay
 * 投递到进程内事件总线，再由 governance 的 {@code UsageMeasurementOutboxRelayListener}
 * 消费落库。三条消费路径都调同一个 {@code record()}，幂等键（租户、sourceType、
 * sourceId 唯一约束）与租户隔离语义不变。
 */
@Slf4j
@Component
public class UsageEventListener {

    /** 领域事件发布器，用量信封的投递通道，provider 决定最终消费路径。 */
    private final DomainEventPublisher eventPublisher;

    /**
     * 注入领域事件发布器；模型与向量化用量事件统一经它投递，
     * 由 provider 决定进程内直达、postgres-outbox relay 或 Kafka 消费落库。
     *
     * @param eventPublisher 领域事件发布器，用量信封的投递通道
     */
    public UsageEventListener(DomainEventPublisher eventPublisher) {
        this.eventPublisher = eventPublisher;
    }

    /** 监听 LLM 模型调用事件 */
    @EventListener
    @Async
    public void onModelCall(ModelCallEvent event) {
        if (event.getGenerationRunId() != null && !event.getGenerationRunId().isBlank()) return;
        if (!attributable(event.getTenantId(), event.getUserId())) {
            log.warn(
                    "Ignoring unattributed model usage event: tenantPresent={}, userPresent={},"
                            + " platform={}, model={}",
                    event.getTenantId() != null,
                    event.getUserId() != null,
                    event.getPlatform(),
                    event.getModel());
            return;
        }
        ActorContext actor = actor(event.getTenantId(), event.getUserId());
        UsageMeasurement measurement =
                new UsageMeasurement(
                        UsageSourceType.MODEL_INVOCATION,
                        event.getSourceId(),
                        event.getPromptTokens(),
                        event.getCompletionTokens(),
                        BigDecimal.ZERO,
                        event.getLatencyMs(),
                        Map.of(
                                "usageType",
                                "LLM",
                                "platform",
                                event.getPlatform(),
                                "model",
                                event.getModel()));
        deliver(actor, envelope(actor, event.getCorrelationId(), measurement));
    }

    /** 监听 Embedding 向量化调用事件 */
    @EventListener
    @Async
    public void onEmbeddingCall(EmbeddingCallEvent event) {
        if (!attributable(event.getTenantId(), event.getUserId())) {
            log.warn(
                    "Ignoring unattributed embedding usage event: tenantPresent={}, userPresent={},"
                            + " model={}",
                    event.getTenantId() != null,
                    event.getUserId() != null,
                    event.getModel());
            return;
        }
        ActorContext actor = actor(event.getTenantId(), event.getUserId());
        UsageMeasurement measurement =
                new UsageMeasurement(
                        UsageSourceType.KNOWLEDGE_INDEXING,
                        event.getSourceId(),
                        event.getEstimatedTokens(),
                        0,
                        BigDecimal.ZERO,
                        event.getLatencyMs(),
                        Map.of(
                                "usageType",
                                "EMBEDDING",
                                "model",
                                event.getModel(),
                                "textLength",
                                Integer.toString(event.getTextLength()),
                                "estimatedTokens",
                                Integer.toString(event.getEstimatedTokens()),
                                "vectorCount",
                                Integer.toString(event.getVectorCount())));
        deliver(actor, envelope(actor, event.getCorrelationId(), measurement));
    }

    /**
     * 投递用量事件：统一走 {@link DomainEventPublisher}，由 provider 决定
     * 进程内直达、outbox relay 或 Kafka 投递（见类注释）。
     */
    private void deliver(ActorContext actor, DomainEventEnvelope<UsageMeasurement> envelope) {
        TenantScope.withTenant(
                actor.tenantId(),
                () -> {
                    eventPublisher.publish(envelope);
                    return null;
                });
    }

    private static boolean attributable(TenantId tenantId, UserId userId) {
        return tenantId != null && userId != null;
    }

    private static ActorContext actor(TenantId tenantId, UserId userId) {
        return new ActorContext(tenantId, userId, false);
    }

    private static DomainEventEnvelope<UsageMeasurement> envelope(
            ActorContext actor, CorrelationId correlationId, UsageMeasurement measurement) {
        CorrelationId effectiveCorrelationId =
                correlationId == null ? CorrelationId.random() : correlationId;
        return new DomainEventEnvelope<>(
                actor.tenantId(),
                actor.userId(),
                effectiveCorrelationId,
                Instant.now(),
                measurement);
    }
}
