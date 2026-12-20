package com.shiyu.ai.composition.integration.governance;

import com.shiyu.ai.conversation.contract.api.GenerationUsageSink;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.governance.contract.UsageGovernance;
import com.shiyu.ai.governance.contract.UsageMeasurement;
import com.shiyu.ai.governance.contract.UsageSourceType;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.CorrelationId;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.kernel.event.DomainEventEnvelope;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;

/**
 * 把会话生成用量转记到治理层：以显式租户与属主用户构造 ActorContext，将 prompt/completion
 * token（钳制到 [0, Integer.MAX_VALUE]）、延迟及平台、模型、会话元数据包装为 UsageMeasurement
 * 事件上报；无租户与属主的重载直接抛异常，禁止无主用量入账。
 */
@Component
public class ConversationUsageSink implements GenerationUsageSink {
    /**
     * 治理层用量记录入口。
     */
    private final UsageGovernance usage;

    /**
     * 注入治理层用量记录入口。
     *
     * @param usage 用量上报契约，completed 时以事件信封形式写入。
     */
    public ConversationUsageSink(UsageGovernance usage) {
        this.usage = usage;
    }

    /**
     * 无租户与属主信息时拒绝记账，强制调用方走三参重载。
     *
     * @param run 已完成的生成运行，本重载不读取其字段。
     */
    @Override
    public void completed(GenerationRun run) {
        throw new IllegalArgumentException(
                "Generation usage requires explicit tenant and owner user");
    }

    /**
     * 将一次生成的 token 用量与延迟按属主记入治理层，元数据带平台、模型、会话与生成 id。
     *
     * @param run 已完成的生成运行，提供 token 数、延迟与模型信息。
     * @param tenantId 用量归属租户。
     * @param ownerUserId 用量归属用户。
     */
    @Override
    public void completed(GenerationRun run, TenantId tenantId, UserId ownerUserId) {
        ActorContext actor = new ActorContext(tenantId, ownerUserId, false);
        UsageMeasurement measurement =
                new UsageMeasurement(
                        UsageSourceType.CONVERSATION_GENERATION,
                        run.id(),
                        safe(run.promptTokens()),
                        safe(run.completionTokens()),
                        null,
                        Math.max(0L, run.latencyMs()),
                        Map.of(
                                "usageType",
                                "LLM",
                                "platform",
                                run.platform(),
                                "model",
                                run.model(),
                                "sessionId",
                                run.conversationId(),
                                "generationRunId",
                                run.id()));
        usage.record(
                actor,
                new DomainEventEnvelope<>(
                        actor.tenantId(),
                        actor.userId(),
                        CorrelationId.random(),
                        Instant.now(),
                        measurement));
    }

    private static int safe(long value) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, value));
    }
}
