package com.shiyu.ai.conversation.implementation.application;

import com.shiyu.ai.agent.contract.runtime.AiRunEventType;
import com.shiyu.ai.agent.contract.runtime.AiRuntimePort;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.GenerationEventType;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.model.contract.model.ChatResponse;

import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * 模型流事件处理：把 provider 的增量事件写入本地投影并镜像到 runtime 运行。
 *
 * <p>DELTA 累积答案；USAGE 事件落库用量并上报 runtime；FAILED/CANCELLED 事件触发终态收尾；
 * 已取消或已终态的运行直接忽略后续事件。
 */
@Slf4j
final class GenerationStreamProcessor {
    private final GenerationRepository generations;
    private final AiRuntimePort runtime;
    private final GenerationFinisher finisher;

    GenerationStreamProcessor(
            GenerationRepository generations, AiRuntimePort runtime, GenerationFinisher finisher) {
        this.generations = generations;
        this.runtime = runtime;
        this.finisher = finisher;
    }

    /** 处理一条流事件（流回调线程没有租户上下文，先进入租户上下文再处理）。 */
    void onEvent(
            ChatResponse value, GenerationExecutionContext context, StringBuilder answer) {
        context.inTenantScope(() -> onEventInTenantScope(value, context, answer));
    }

    private void onEventInTenantScope(
            ChatResponse value, GenerationExecutionContext context, StringBuilder answer) {
        GenerationRun persisted =
                generations
                        .find(
                                context.currentRun().id(),
                                context.tenantId(),
                                context.ownerUserId())
                        .orElse(context.currentRun());
        if (persisted.status() == GenerationStatus.CANCELLED || persisted.cancelRequested()) return;
        String type = value.getEventType() == null ? "DELTA" : value.getEventType();
        if ("COMPLETED".equals(type)) return;
        if ("FAILED".equals(type) || "CANCELLED".equals(type)) {
            finisher.finishProviderTerminal(
                    context,
                    "CANCELLED".equals(type) ? GenerationStatus.CANCELLED : GenerationStatus.FAILED,
                    value.getErrorCode(),
                    value.getErrorMessage(),
                    value.getProviderRequestId());
            return;
        }
        GenerationEventType eventType;
        try {
            eventType = GenerationEventType.valueOf(type);
        } catch (IllegalArgumentException ex) {
            log.warn(
                    "未知流事件类型，降级为 DELTA: generationId={}, eventType={}",
                    context.currentRun().id(),
                    type.length() > 64 ? type.substring(0, 64) : type);
            eventType = GenerationEventType.DELTA;
        }
        if (eventType == GenerationEventType.DELTA && value.getContent() != null)
            answer.append(value.getContent());
        String payload =
                switch (eventType) {
                    case DELTA -> Objects.toString(value.getContent(), "");
                    case REASONING_DELTA -> Objects.toString(value.getReasoningContent(), "");
                    case TOOL_CALL ->
                            JSONUtils.toJsonString(
                                    Map.of(
                                            "id",
                                            value.getToolCallId(),
                                            "name",
                                            value.getToolName(),
                                            "arguments",
                                            Objects.toString(value.getToolArguments(), "{}")));
                    case USAGE -> JSONUtils.toJsonString(usagePayload(value));
                    default -> "{}";
                };
        int sequence = context.nextSequence();
        context.appendProjection(context.currentRun(), sequence, eventType, payload);
        if (runtime != null && context.runtimeRun() != null) {
            AiRunEventType runtimeType =
                    switch (eventType) {
                        case TOOL_CALL -> AiRunEventType.MODEL_TOOL_CALL_DELTA;
                        case REASONING_DELTA -> AiRunEventType.MODEL_REASONING_DELTA;
                        case USAGE -> AiRunEventType.MODEL_USAGE;
                        case BLOCK_STARTED -> AiRunEventType.MODEL_BLOCK_STARTED;
                        case BLOCK_COMPLETED -> AiRunEventType.MODEL_BLOCK_COMPLETED;
                        default -> AiRunEventType.MODEL_DELTA;
                    };
            runtime.append(
                    context.runtimeRun(),
                    runtimeType,
                    payload,
                    true,
                    "turn-" + context.currentRun().id(),
                    "model-" + context.currentRun().id(),
                    value.getProviderRequestId());
        }
        if (eventType == GenerationEventType.USAGE) {
            GenerationRun before = context.currentRun();
            GenerationRun usage =
                    withUsageAndSequence(before, value, sequence, before.version() + 1);
            if (generations.update(usage, before.version()) == 1) context.setCurrentRun(usage);
            if (runtime != null && context.runtimeRun() != null) {
                runtime.recordUsage(
                        context.runtimeRun().id(),
                        context.tenantId(),
                        context.ownerUserId(),
                        value.getPromptTokens() == null
                                ? usage.promptTokens()
                                : value.getPromptTokens(),
                        value.getCompletionTokens() == null
                                ? usage.completionTokens()
                                : value.getCompletionTokens(),
                        value.isEstimatedUsage(),
                        null);
            }
        } else {
            context.updateCurrentRun(s -> withUsageAndSequence(s, value, sequence, s.version()));
            generations.touchRunning(context.currentRun().id(), context.tenantId());
        }
    }

    private GenerationRun withUsageAndSequence(
            GenerationRun s, ChatResponse value, int sequence, long version) {
        long prompt = value.getPromptTokens() == null ? s.promptTokens() : value.getPromptTokens();
        long completion =
                value.getCompletionTokens() == null
                        ? s.completionTokens()
                        : value.getCompletionTokens();
        return new GenerationRun(
                s.id(),
                s.conversationId(),
                s.inputMessageId(),
                s.assistantMessageId(),
                s.speakerId(),
                s.platform(),
                s.model(),
                s.status(),
                prompt,
                completion,
                s.latencyMs(),
                s.errorCode(),
                sequence,
                s.cancelRequested(),
                version,
                s.createdAt(),
                Instant.now());
    }

    /** 用量事件的投影载荷。 */
    private static Map<String, Object> usagePayload(ChatResponse value) {
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("promptTokens", value.getPromptTokens());
        payload.put("completionTokens", value.getCompletionTokens());
        payload.put("totalTokens", value.getTotalTokens());
        payload.put("estimated", value.isEstimatedUsage());
        return payload;
    }
}
