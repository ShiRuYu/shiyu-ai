package com.shiyu.ai.conversation.implementation.application;

import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.contract.runtime.AiRuntimePort;
import com.shiyu.ai.conversation.implementation.domain.model.GenerationEvent;
import com.shiyu.ai.conversation.implementation.domain.model.GenerationEventType;
import com.shiyu.ai.conversation.contract.model.GenerationRun;
import com.shiyu.ai.conversation.implementation.domain.port.GenerationRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.UnaryOperator;

/**
 * 单次生成运行的可变执行上下文。
 *
 * <p>一次 {@code start()} 调用内的流处理、终态收尾与配额心跳共享同一份运行状态：当前持久化快照、
 * 关联的 runtime 运行、事件序号。把这份状态收拢到一处，各协作类不再以 5 个零散参数传递同一组值。
 */
final class GenerationExecutionContext {
    private final GenerationRepository generations;
    private final AiRuntimePort runtime;
    private final AtomicReference<GenerationRun> state;
    private final AtomicReference<AiRun> runtimeState = new AtomicReference<>();
    private final AtomicInteger nextSequence = new AtomicInteger(0);
    private final long tenantId;
    private final long ownerUserId;

    GenerationExecutionContext(
            GenerationRepository generations,
            AiRuntimePort runtime,
            GenerationRun running,
            long tenantId,
            long ownerUserId) {
        this.generations = generations;
        this.runtime = runtime;
        this.state = new AtomicReference<>(running);
        this.tenantId = tenantId;
        this.ownerUserId = ownerUserId;
    }

    GenerationRun currentRun() {
        return state.get();
    }

    void setCurrentRun(GenerationRun run) {
        state.set(run);
    }

    void updateCurrentRun(UnaryOperator<GenerationRun> update) {
        state.updateAndGet(update);
    }

    AiRun runtimeRun() {
        return runtimeState.get();
    }

    void setRuntimeRun(AiRun run) {
        runtimeState.set(run);
    }

    /** 取下一个事件序号（自增）。 */
    int nextSequence() {
        return nextSequence.getAndIncrement();
    }

    long tenantIdValue() {
        return tenantId;
    }

    long ownerUserId() {
        return ownerUserId;
    }

    TenantId tenantId() {
        return new TenantId(tenantId);
    }

    ActorContext actor() {
        return new ActorContext(new TenantId(tenantId), new UserId(ownerUserId), false);
    }

    /** 在租户上下文内执行一段操作（流回调与终态收尾的线程没有租户上下文）。 */
    void inTenantScope(Runnable action) {
        TenantScope.withTenant(
                new TenantId(tenantId),
                () -> {
                    action.run();
                    return null;
                });
    }

    /**
     * 追加一条生成事件投影。runtime 接管事件流时跳过本地投影，避免双份事件存储。
     *
     * @param run 归属的运行记录。
     * @param sequence 事件序号。
     * @param type 事件类型。
     * @param payload 事件载荷。
     */
    void appendProjection(GenerationRun run, int sequence, GenerationEventType type, String payload) {
        if (runtime != null) return;
        generations.appendEvent(
                new GenerationEvent(run.id(), sequence, type, payload, Instant.now()),
                new TenantId(tenantId));
    }
}
