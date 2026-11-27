package com.shiyu.ai.composition.integration.governance;

import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.common.event.config.EventInfrastructureProperties;
import com.shiyu.ai.governance.contract.UsageGovernance;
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
 * 处理 用量 事件 相关事件或请求，并推进后续业务流程。
 *
 * <p>用量事件不再直调 {@code usageGovernance.record()}，而是经 {@link DomainEventPublisher}
 * 投递：in-process 下由 governance 的 {@code UsageMeasurementEventListener} 在进程内接收并
 * 落库；kafka 下先写 outbox 行、relay 投递到 Kafka，再由 governance 的
 * {@code UsageMeasurementKafkaConsumer} 消费落库。两条消费路径都调同一个
 * {@code record()}，幂等键（租户、sourceType、sourceId 唯一约束）与租户隔离语义不变。
 *
 * <p>例外：provider 为 postgres-outbox 时仍直调 {@code record()}。该 provider 在
 * common-event 里只有写行、没有 relay，投递后无人消费，用量会悄悄丢失；等 relay 补上后可
 * 去掉该分支。
 */
@Slf4j
@Component
public class UsageEventListener {

    /**
     * usageGovernance 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final UsageGovernance usageGovernance;

    /**
     * eventPublisher 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final DomainEventPublisher eventPublisher;

    /**
     * eventProperties 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final EventInfrastructureProperties eventProperties;

    /**
     * 执行 用量 事件 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param usageGovernance 用于完成本次业务处理的 usageGovernance 参数。
     * @param eventPublisher 用于完成本次业务处理的 eventPublisher 参数。
     * @param eventProperties 用于完成本次业务处理的 eventProperties 参数。
     */
    public UsageEventListener(
            UsageGovernance usageGovernance,
            DomainEventPublisher eventPublisher,
            EventInfrastructureProperties eventProperties) {
        this.usageGovernance = usageGovernance;
        this.eventPublisher = eventPublisher;
        this.eventProperties = eventProperties;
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
     * 投递用量事件：默认走 {@link DomainEventPublisher}；只有 postgres-outbox
     * provider 没有 relay 时才直调 {@code record()} 兜底（见类注释）。
     */
    private void deliver(ActorContext actor, DomainEventEnvelope<UsageMeasurement> envelope) {
        TenantScope.withTenant(
                actor.tenantId(),
                () -> {
                    if ("postgres-outbox".equals(eventProperties.normalizedProvider())) {
                        usageGovernance.record(actor, envelope);
                    } else {
                        eventPublisher.publish(envelope);
                    }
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
