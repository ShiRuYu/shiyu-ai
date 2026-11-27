package com.shiyu.ai.conversation.implementation.application;

import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.contract.runtime.AiRunContext;
import com.shiyu.ai.agent.contract.runtime.AiRunEventType;
import com.shiyu.ai.agent.contract.runtime.AiRunSource;
import com.shiyu.ai.agent.contract.runtime.AiRunStatus;
import com.shiyu.ai.agent.contract.runtime.AiRuntimePort;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.contract.model.GenerationStatus;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.Objects;

/**
 * 把一次生成与 AI Runtime 的一次运行关联起来，并按乐观锁重试一次。
 *
 * <p>链接分两种结果：成功时返回已关联 runtime 运行 id 的运行记录与新建的 runtime 运行；
 * 并发终态已抢先落库时（运行记录不再是 RUNNING），按终态收尾 runtime 运行并返回抢先的最新记录，
 * 调用方直接结束本次启动。第二次乐观锁冲突仍未解决时抛错，与拆分前一致。
 */
final class GenerationRuntimeLinker {
    private final GenerationRepository generations;
    private final AiRuntimePort runtime;

    GenerationRuntimeLinker(GenerationRepository generations, AiRuntimePort runtime) {
        this.generations = generations;
        this.runtime = runtime;
    }

    /** 链接结果：成功关联，或并发终态已抢先。 */
    sealed interface LinkOutcome {
        /** 成功关联：可继续推进的运行记录与新建的 runtime 运行。 */
        record Linked(GenerationRun traced, AiRun runtimeRun) implements LinkOutcome {}

        /** 并发终态已抢先：最新运行记录，runtime 运行已按该终态收尾。 */
        record Terminated(GenerationRun latest) implements LinkOutcome {}
    }

    LinkOutcome link(
            GenerationRun running,
            GenerationRun created,
            GenerationInputPreparer.PreparedGeneration prepared,
            TenantId tenantId,
            long ownerUserId) {
        AiRun runtimeRun =
                runtime.startRun(
                        new AiRunContext(
                                tenantId,
                                ownerUserId,
                                null,
                                null,
                                prepared.conversation().id(),
                                created.id(),
                                null,
                                null,
                                java.util.Map.of()),
                        AiRunSource.GENERATION,
                        created.id(),
                        created.model(),
                        JSONUtils.toJsonString(prepared.messages()));
        GenerationRun traced = running.withRuntimeRunId(runtimeRun.id());
        if (generations.update(traced, running.version()) == 1) {
            appendLinkEvents(runtimeRun, created, prepared);
            return new LinkOutcome.Linked(traced, runtimeRun);
        }
        GenerationRun latest =
                generations
                        .find(created.id(), tenantId, ownerUserId)
                        .orElseThrow(
                                () ->
                                        new IllegalStateException(
                                                "generation disappeared during runtime startup"));
        if (latest.status() != GenerationStatus.RUNNING) {
            finishRuntimeForTerminal(runtimeRun, latest, tenantId, ownerUserId);
            return new LinkOutcome.Terminated(latest);
        }
        GenerationRun latestTraced = latest.withRuntimeRunId(runtimeRun.id());
        if (generations.update(latestTraced, latest.version()) != 1) {
            GenerationRun changed =
                    generations
                            .find(created.id(), tenantId, ownerUserId)
                            .orElseThrow(
                                    () ->
                                            new IllegalStateException(
                                                    "generation disappeared during runtime startup"));
            if (changed.status() != GenerationStatus.RUNNING) {
                runtime.finish(
                        runtimeRun.id(),
                        tenantId,
                        ownerUserId,
                        changed.status() == GenerationStatus.CANCELLED
                                ? AiRunStatus.CANCELLED
                                : AiRunStatus.FAILED,
                        changed.status() == GenerationStatus.CANCELLED
                                ? "CLIENT_CANCELLED"
                                : Objects.toString(changed.errorCode(), "GENERATION_TERMINAL"));
                return new LinkOutcome.Terminated(changed);
            }
            throw new IllegalStateException("generation was modified while linking runtime run");
        }
        appendLinkEvents(runtimeRun, created, prepared);
        return new LinkOutcome.Linked(latestTraced, runtimeRun);
    }

    /** 链接成功后向 runtime 运行追加启动事件（回合/步骤/提示词/模型启动）。 */
    private void appendLinkEvents(
            AiRun runtimeRun,
            GenerationRun created,
            GenerationInputPreparer.PreparedGeneration prepared) {
        String turnId = "turn-" + created.id();
        String stepId = "model-" + created.id();
        runtime.append(runtimeRun, AiRunEventType.TURN_STARTED, "{}", true, turnId, null, null);
        runtime.append(runtimeRun, AiRunEventType.STEP_STARTED, "{}", true, turnId, stepId, null);
        runtime.append(
                runtimeRun,
                AiRunEventType.PROMPT_ASSEMBLED,
                JSONUtils.toJsonString(
                        java.util.Map.of(
                                "messageCount",
                                prepared.messages().size(),
                                "estimatedTokens",
                                prepared.estimatedPromptTokens())),
                true,
                turnId,
                "prompt-" + created.id(),
                null);
        runtime.append(runtimeRun, AiRunEventType.MODEL_STARTED, "{}", true, turnId, stepId, null);
    }

    /** 并发终态抢先时，按抢先终态收尾 runtime 运行。 */
    private void finishRuntimeForTerminal(
            AiRun runtimeRun, GenerationRun latest, TenantId tenantId, long ownerUserId) {
        AiRunStatus runtimeStatus =
                latest.status() == GenerationStatus.CANCELLED
                        ? AiRunStatus.CANCELLED
                        : latest.status() == GenerationStatus.FAILED
                                ? AiRunStatus.FAILED
                                : AiRunStatus.COMPLETED;
        runtime.finish(
                runtimeRun.id(),
                tenantId,
                ownerUserId,
                runtimeStatus,
                runtimeStatus == AiRunStatus.FAILED
                        ? Objects.toString(latest.errorCode(), "GENERATION_TERMINAL")
                        : runtimeStatus == AiRunStatus.CANCELLED ? "CLIENT_CANCELLED" : null);
    }
}
