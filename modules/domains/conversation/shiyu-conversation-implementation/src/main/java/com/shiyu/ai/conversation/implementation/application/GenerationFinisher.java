package com.shiyu.ai.conversation.implementation.application;

import com.shiyu.ai.agent.contract.runtime.AiRunEventType;
import com.shiyu.ai.conversation.contract.api.GenerationAdmission;
import com.shiyu.ai.conversation.contract.api.GenerationUsageSink;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.conversation.implementation.domain.model.ContentPart;
import com.shiyu.ai.conversation.implementation.domain.model.Conversation;
import com.shiyu.ai.conversation.implementation.domain.model.ConversationMessage;
import com.shiyu.ai.conversation.implementation.domain.model.GenerationEventType;
import com.shiyu.ai.conversation.implementation.domain.model.MessageRole;
import com.shiyu.ai.conversation.implementation.domain.model.MessageStatus;
import com.shiyu.ai.conversation.implementation.domain.port.ConversationRepository;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.kernel.context.UserId;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 生成终态收尾：成功、失败与 provider 侧终态三条路径。
 *
 * <p>三条路径共享同一终态分发：配置了后处理服务时把终态清理交给它；否则按终态结算或释放配额预留并上报用量。
 * 终态落库本身是乐观锁条件更新（成功路径走带事务的 {@code completeGeneration}），收尾只对 RUNNING
 * 的运行生效，重复终态调用直接返回。
 */
final class GenerationFinisher {
    private final GenerationRepository generations;
    private final ConversationRepository conversations;
    private final GenerationUsageSink usageSink;
    private final GenerationAdmission admission;
    private final GenerationPostProcessingService postProcessing;

    GenerationFinisher(
            GenerationRepository generations,
            ConversationRepository conversations,
            GenerationUsageSink usageSink,
            GenerationAdmission admission,
            GenerationPostProcessingService postProcessing) {
        this.generations = generations;
        this.conversations = conversations;
        this.usageSink = usageSink;
        this.admission = admission;
        this.postProcessing = postProcessing;
    }

    /** provider 侧终态（流事件 FAILED/CANCELLED 或配额预留过期）。 */
    void finishProviderTerminal(
            GenerationExecutionContext context, GenerationStatus terminal, String errorCode) {
        context.inTenantScope(() -> finishProviderTerminalInTenantScope(context, terminal, errorCode));
    }

    private void finishProviderTerminalInTenantScope(
            GenerationExecutionContext context, GenerationStatus terminal, String errorCode) {
        GenerationRun current =
                generations
                        .find(
                                context.currentRun().id(),
                                context.tenantId(),
                                context.ownerUserId())
                        .orElse(context.currentRun());
        if (current.status() != GenerationStatus.RUNNING) return;
        GenerationRun next = current.transition(terminal);
        next =
                new GenerationRun(
                        next.id(),
                        next.conversationId(),
                        next.inputMessageId(),
                        next.assistantMessageId(),
                        next.speakerId(),
                        next.platform(),
                        next.model(),
                        next.status(),
                        next.promptTokens(),
                        next.completionTokens(),
                        java.time.Duration.between(current.createdAt(), Instant.now()).toMillis(),
                        terminal == GenerationStatus.FAILED
                                ? Objects.toString(errorCode, "provider_failed")
                                : null,
                        next.lastEventSequence(),
                        terminal == GenerationStatus.CANCELLED,
                        next.version(),
                        next.createdAt(),
                        Instant.now());
        int terminalSequence = context.nextSequence();
        GenerationRun persistedTerminal =
                new GenerationRun(
                        next.id(), next.conversationId(), next.inputMessageId(), next.assistantMessageId(),
                        next.speakerId(), next.platform(), next.model(), next.status(), next.promptTokens(),
                        next.completionTokens(), next.latencyMs(), next.errorCode(), terminalSequence,
                        next.cancelRequested(), next.version(), next.createdAt(), next.updatedAt(),
                        context.runtimeRun() == null
                                ? next.runtimeRunId()
                                : context.runtimeRun().id());
        if (conversations.transitionRunningGeneration(
                        persistedTerminal, current.version(), context.ownerUserId(), List.of())
                != 1) return;
        context.appendProjection(
                persistedTerminal,
                terminalSequence,
                terminal == GenerationStatus.CANCELLED
                        ? GenerationEventType.CANCELLED
                        : GenerationEventType.FAILED,
                terminal == GenerationStatus.CANCELLED
                        ? "{}"
                        : Objects.toString(errorCode, "provider_failed"));
        context.setCurrentRun(persistedTerminal);
        dispatchTerminal(
                persistedTerminal,
                () -> {
                    try {
                        admission.release(context.actor(), persistedTerminal);
                    } catch (RuntimeException ignored) {
                    }
                    if (terminal == GenerationStatus.FAILED) {
                        try {
                            usageSink.failed(persistedTerminal);
                        } catch (RuntimeException ignored) {
                        }
                    }
                });
    }

    /** 流正常结束：写回助手消息并终态为 COMPLETED。 */
    void finishSuccess(GenerationExecutionContext context, String answer) {
        context.inTenantScope(() -> finishSuccessInTenantScope(context, answer));
    }

    private void finishSuccessInTenantScope(
            GenerationExecutionContext context, String answer) {
        GenerationRun current =
                generations
                        .find(
                                context.currentRun().id(),
                                context.tenantId(),
                                context.ownerUserId())
                        .orElse(context.currentRun());
        if (current.status() != GenerationStatus.RUNNING || current.cancelRequested()) return;
        ConversationMessage input =
                conversations
                        .findMessage(
                                current.inputMessageId(), context.tenantId(), context.ownerUserId())
                        .orElseThrow();
        Conversation conversation =
                conversations
                        .findConversation(
                                input.conversationId(), context.tenantId(), context.ownerUserId())
                        .orElseThrow();
        ConversationMessage assistant =
                new ConversationMessage(
                        UUID.randomUUID().toString(),
                        conversation.id(),
                        input.id(),
                        null,
                        MessageRole.ASSISTANT,
                        List.of(ContentPart.text(answer)),
                        java.util.Map.of(),
                        MessageStatus.COMPLETED,
                        input.sequence() + 1,
                        current.id(),
                        Instant.now(),
                        Instant.now());
        Conversation updated =
                new Conversation(
                        conversation.id(),
                        conversation.tenantId(),
                        conversation.ownerUserId(),
                        conversation.sceneType(),
                        conversation.title(),
                        conversation.status(),
                        conversation.parentConversationId(),
                        conversation.branchFromMessageId(),
                        assistant.id(),
                        conversation.rollingSummary(),
                        conversation.platform(),
                        conversation.model(),
                        conversation.version() + 1,
                        conversation.createdAt(),
                        Instant.now());
        int sequence = context.nextSequence();
        GenerationRun completed = current.transition(GenerationStatus.COMPLETED);
        completed =
                new GenerationRun(
                        completed.id(),
                        completed.conversationId(),
                        completed.inputMessageId(),
                        assistant.id(),
                        completed.speakerId(),
                        completed.platform(),
                        completed.model(),
                        completed.status(),
                        completed.promptTokens(),
                        Math.max(completed.completionTokens(), Math.max(1, answer.length() / 4)),
                        java.time.Duration.between(current.createdAt(), Instant.now()).toMillis(),
                        null,
                        sequence,
                        false,
                        completed.version(),
                        completed.createdAt(),
                        Instant.now());
        List<AiRunEventType> runtimeTerminalEvents =
                context.runtimeRun() == null
                        ? List.of()
                        : List.of(
                                AiRunEventType.MODEL_COMPLETED,
                                AiRunEventType.STEP_COMPLETED,
                                AiRunEventType.TURN_COMPLETED);
        if (context.runtimeRun() != null)
            completed = completed.withRuntimeRunId(context.runtimeRun().id());
        GenerationRun terminal = completed;
        final int completedRows;
        try {
            completedRows =
                    conversations.completeGeneration(
                            completed,
                            current.version(),
                            assistant,
                            updated,
                            conversation.version(),
                            runtimeTerminalEvents);
        } catch (RuntimeException completionFailure) {
            finishFailureInTenantScope(context, completionFailure);
            return;
        }
        if (completedRows != 1) {
            finishFailureInTenantScope(
                    context, new IllegalStateException("generation completion conflicted"));
            return;
        }
        context.appendProjection(terminal, sequence, GenerationEventType.COMPLETED, "{}");
        context.setCurrentRun(terminal);
        dispatchTerminal(
                terminal,
                () -> {
                    try {
                        admission.settle(context.actor(), terminal);
                        usageSink.completed(
                                terminal,
                                context.tenantId(),
                                new UserId(context.ownerUserId()));
                    } catch (RuntimeException ignored) {
                    }
                });
    }

    /** 本地失败（流错误、启动异常、终态落库冲突）。 */
    void finishFailure(GenerationExecutionContext context, Throwable error) {
        context.inTenantScope(() -> finishFailureInTenantScope(context, error));
    }

    private void finishFailureInTenantScope(
            GenerationExecutionContext context, Throwable error) {
        GenerationRun current = context.currentRun();
        GenerationRun persisted =
                generations
                        .find(current.id(), context.tenantId(), context.ownerUserId())
                        .orElse(current);
        if (persisted.status() != GenerationStatus.RUNNING) return;
        GenerationRun failed = persisted.transition(GenerationStatus.FAILED);
        failed =
                new GenerationRun(
                        failed.id(),
                        failed.conversationId(),
                        failed.inputMessageId(),
                        failed.assistantMessageId(),
                        failed.speakerId(),
                        failed.platform(),
                        failed.model(),
                        failed.status(),
                        failed.promptTokens(),
                        failed.completionTokens(),
                        0,
                        error.getClass().getSimpleName(),
                        failed.lastEventSequence(),
                        false,
                        failed.version(),
                        failed.createdAt(),
                        Instant.now());
        int terminalSequence = context.nextSequence();
        GenerationRun persistedFailure =
                new GenerationRun(
                        failed.id(), failed.conversationId(), failed.inputMessageId(), failed.assistantMessageId(),
                        failed.speakerId(), failed.platform(), failed.model(), failed.status(),
                        failed.promptTokens(), failed.completionTokens(), failed.latencyMs(), failed.errorCode(),
                        terminalSequence, failed.cancelRequested(), failed.version(), failed.createdAt(),
                        failed.updatedAt(), context.runtimeRun() == null ? failed.runtimeRunId() : context.runtimeRun().id());
        if (conversations.transitionRunningGeneration(
                        persistedFailure, persisted.version(), context.ownerUserId(), List.of())
                != 1) {
            return;
        }
        context.appendProjection(
                persistedFailure, terminalSequence, GenerationEventType.FAILED,
                error.getClass().getSimpleName());
        context.setCurrentRun(persistedFailure);
        dispatchTerminal(
                persistedFailure,
                () -> {
                    try {
                        admission.release(context.actor(), persistedFailure);
                    } catch (RuntimeException ignored) {
                    }
                    try {
                        usageSink.failed(persistedFailure);
                    } catch (RuntimeException ignored) {
                    }
                });
    }

    /**
     * 终态清理分发：配置了后处理服务时由它接管（控制器完成终态转换后也会调它排队处理）；
     * 否则执行调用方给出的配额结算/释放与用量上报，异常各自吞掉，不让终态收尾失败。
     */
    private void dispatchTerminal(GenerationRun terminal, Runnable fallback) {
        if (postProcessing != null) {
            postProcessing.processGeneration(terminal.id());
            return;
        }
        fallback.run();
    }
}
