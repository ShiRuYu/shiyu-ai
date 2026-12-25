package com.shiyu.ai.agent.implementation.runtime.service;

import com.shiyu.ai.agent.AgentDefinition;
import com.shiyu.ai.agent.AgentVersion;
import com.shiyu.ai.agent.contract.FailureSummary;
import com.shiyu.ai.agent.contract.node.NodeActorContext;
import com.shiyu.ai.agent.contract.node.NodeDeltaSink;
import com.shiyu.ai.agent.contract.runtime.AiRun;
import com.shiyu.ai.agent.contract.runtime.AiRunEventType;
import com.shiyu.ai.agent.implementation.checkpoint.AgentGraphCheckpointSaver;
import com.shiyu.ai.agent.implementation.checkpoint.Checkpoint;
import com.shiyu.ai.agent.implementation.checkpoint.CheckpointStore;
import com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO;
import com.shiyu.ai.agent.implementation.execution.AgentExecutionStatusMapper;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.execution.ExecutionStatus;
import com.shiyu.ai.agent.implementation.graph.StateGraphBuilder;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntimeStateStore;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.error.ControlFlowSignalException;

import lombok.extern.slf4j.Slf4j;

import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import org.bsc.langgraph4j.CompileConfig;
import org.bsc.langgraph4j.GraphInput;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.streaming.StreamingOutput;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 编排 Agent 流式执行的订阅、节点输出、暂停关流与终态事件。
 *
 * <p>核心暂停、恢复、取消和检查点判定仍由 {@link AgentExecutionLifecycle} 持有；
 * 本组件通过回调复用同一套暂停门与检查点记录逻辑，避免复制并发语义。
 */
@Slf4j
final class AgentExecutionStreamOrchestrator {
    private final AgentExecutor agentExecutor;
    private final CheckpointStore checkpointStore;
    private final AgentRuntimeStateStore stateStore;
    private final AgentExecutionEventCoordinator events;
    private final ConcurrentMap<String, Thread> executionWorkers;
    private final Callbacks callbacks;

    /**
     * 创建流式执行编排器。
     *
     * @param agentExecutor 提供流式全局超时配置
     * @param checkpointStore 保存流式执行检查点
     * @param stateStore 读写权威执行状态
     * @param events 发布领域事件并投影运行记录
     * @param executionWorkers 与核心生命周期共享的工作线程注册表
     * @param callbacks 复用核心生命周期的创建、启动、暂停门与检查点记录逻辑
     */
    AgentExecutionStreamOrchestrator(
            AgentExecutor agentExecutor,
            CheckpointStore checkpointStore,
            AgentRuntimeStateStore stateStore,
            AgentExecutionEventCoordinator events,
            ConcurrentMap<String, Thread> executionWorkers,
            Callbacks callbacks) {
        this.agentExecutor = agentExecutor;
        this.checkpointStore = checkpointStore;
        this.stateStore = stateStore;
        this.events = events;
        this.executionWorkers = executionWorkers;
        this.callbacks = callbacks;
    }

    /** 流式编排复用的核心生命周期回调集合。 */
    record Callbacks(
            CreateExecution createExecution,
            GetAgentDefinition getAgentDefinition,
            RequireVersion requireVersion,
            StartExecution startExecution,
            CheckpointRecorder checkpointRecorder,
            PauseGate pauseGate) {}

    /** 创建尚未启动的执行记录。 */
    @FunctionalInterface
    interface CreateExecution {
        /**
         * 创建执行。
         *
         * @param actor 当前操作者上下文
         * @param agentId Agent 标识
         * @param version 指定版本，可为空
         * @param input 已绑定操作者信息的输入
         * @return 新创建的执行
         */
        Execution create(
                ActorContext actor, String agentId, String version, Map<String, Object> input);
    }

    /** 加载并校验 Agent 定义。 */
    @FunctionalInterface
    interface GetAgentDefinition {
        /**
         * 获取 Agent 定义。
         *
         * @param actor 当前操作者上下文
         * @param agentId Agent 标识
         * @return Agent 定义
         */
        AgentDefinition get(ActorContext actor, String agentId);
    }

    /** 校验指定 Agent 版本图存在。 */
    @FunctionalInterface
    interface RequireVersion {
        /**
         * 获取指定版本。
         *
         * @param definition Agent 定义
         * @param version 版本标识
         * @return 含可执行图的 Agent 版本
         */
        AgentVersion require(AgentDefinition definition, String version);
    }

    /** 启动执行并创建关联运行记录。 */
    @FunctionalInterface
    interface StartExecution {
        /**
         * 启动执行。
         *
         * @param actor 当前操作者上下文
         * @param agentId Agent 标识
         * @param input 已绑定操作者信息的输入
         * @param execution 待启动的执行
         * @return 关联的 AI 运行记录，可为空
         */
        AiRun start(
                ActorContext actor,
                String agentId,
                Map<String, Object> input,
                Execution execution);
    }

    /** 为执行创建检查点记录回调。 */
    @FunctionalInterface
    interface CheckpointRecorder {
        /**
         * 创建检查点记录回调。
         *
         * @param actor 当前操作者上下文
         * @param execution 当前执行
         * @return 接收检查点标识的回调
         */
        Consumer<String> recorder(ActorContext actor, Execution execution);
    }

    /** 为执行创建节点边界暂停门。 */
    @FunctionalInterface
    interface PauseGate {
        /**
         * 创建暂停门。
         *
         * @param actor 当前操作者上下文
         * @param execution 当前执行
         * @return 节点入口查询是否应协作停止的回调
         */
        Supplier<Boolean> gate(ActorContext actor, Execution execution);
    }

    /**
     * 启动流式执行并按原有顺序发出开始、增量、暂停和终态事件。
     *
     * @param actor 当前操作者上下文
     * @param agentId Agent 标识
     * @param version 指定版本；为空时由核心生命周期选择当前版本
     * @param input 调用方输入
     * @return 单次订阅的流式事件序列
     */
    Flux<Map<String, Object>> executeStream(
            ActorContext actor, String agentId, String version, Map<String, Object> input) {
        AtomicBoolean subscribed = new AtomicBoolean();
        return Flux.defer(() -> {
            if (!subscribed.compareAndSet(false, true)) {
                return Flux.<Map<String, Object>>error(
                        new IllegalStateException("同一流式执行不能重复订阅"));
            }
            Map<String, Object> actorInput = AgentExecutionLifecycle.withActor(actor, input);
            AtomicReference<Execution> executionRef = new AtomicReference<>();
            AtomicReference<AiRun> runtimeRunRef = new AtomicReference<>();
            AtomicBoolean cancellationRequested = new AtomicBoolean();
            // 流式执行同样受全局超时约束：从流开始到结束的总耗时上限。
            // 审批暂停期间不产生节点输出，不会触发检查；恢复后续跑时按总耗时判定。
            long streamStartMs = System.currentTimeMillis();
            return Flux.<Map<String, Object>>create(
                    sink -> TenantScope.withTenant(actor.tenantId(), () -> {
                            Thread worker = Thread.currentThread();
                            sink.onCancel(
                                    () -> {
                                        cancellationRequested.set(true);
                                        Execution current = executionRef.get();
                                        if (current == null) return;
                                        RuntimeException persistenceFailure = null;
                                        boolean cancellationAccepted = false;
                                        try {
                                            synchronized (current) {
                                                stateStore.effective(actor, current);
                                                if (current.getStatus() == ExecutionStatus.RUNNING
                                                        && current.cancel()) {
                                                    cancellationAccepted = true;
                                                    stateStore.save(actor, current);
                                                    stateStore.effective(actor, current);
                                                }
                                            }
                                        } catch (RuntimeException failure) {
                                            persistenceFailure = failure;
                                            if (current.getStatus() == ExecutionStatus.RUNNING) {
                                                cancellationAccepted = current.cancel();
                                            }
                                        } finally {
                                            if (cancellationAccepted
                                                    || current.getStatus() == ExecutionStatus.CANCELLED) {
                                                try {
                                                    events.finishRun(runtimeRunRef.get(), current);
                                                } catch (RuntimeException finishFailure) {
                                                    log.warn(
                                                            "客户端断开后终止运行记录失败: executionId={}",
                                                            current.getExecutionId(),
                                                            finishFailure);
                                                }
                                                executionWorkers.computeIfPresent(
                                                        current.getExecutionId(),
                                                        (id, activeWorker) -> {
                                                            AgentCancellationLogContext.mark(activeWorker);
                                                            activeWorker.interrupt();
                                                            return activeWorker;
                                                        });
                                            }
                                        }
                                        if (persistenceFailure != null) {
                                            log.warn(
                                                    "客户端断开后持久化执行取消失败: executionId={}",
                                                    current.getExecutionId(),
                                                    persistenceFailure);
                                        }
                                    });
                            if (cancellationRequested.get() || sink.isCancelled()) return null;
                            Execution execution =
                                    callbacks.createExecution().create(
                                            actor, agentId, version, actorInput);
                            executionRef.set(execution);
                            if (cancellationRequested.get() || sink.isCancelled()) {
                                execution.cancel();
                                stateStore.save(actor, execution);
                                stateStore.cleanup(actor, execution);
                                return null;
                            }
                            AgentDefinition definition = callbacks.getAgentDefinition().get(actor, agentId);
                            AgentVersion agentVersion =
                                    callbacks.requireVersion().require(definition, execution.getVersion());
                            if (cancellationRequested.get()
                                    || sink.isCancelled()
                                    || Thread.currentThread().isInterrupted()) {
                                execution.cancel();
                                stateStore.save(actor, execution);
                                stateStore.cleanup(actor, execution);
                                return null;
                            }
                            AtomicBoolean completedEventPublicationAttempted =
                                    new AtomicBoolean();
                            AiRun runtimeRun;
                            executionWorkers.put(execution.getExecutionId(), worker);
                            try {
                                runtimeRun =
                                        callbacks.startExecution().start(
                                                actor, agentId, actorInput, execution);
                                runtimeRunRef.set(runtimeRun);
                            } catch (RuntimeException startupFailure) {
                                executionWorkers.remove(execution.getExecutionId(), worker);
                                AgentCancellationLogContext.clear(worker);
                                throw startupFailure;
                            }
                            try {
                                execution.refreshState();
                                if (cancellationRequested.get()
                                        || sink.isCancelled()
                                        || execution.getStatus() != ExecutionStatus.RUNNING
                                        || Thread.currentThread().isInterrupted()) {
                                    stateStore.effective(actor, execution);
                                    if (!execution.getStatus().isTerminal()) execution.cancel();
                                    emitStreamTerminal(
                                            actor, agentId, execution, runtimeRun, sink,
                                            completedEventPublicationAttempted,
                                            ExecutionStatus.CANCELLED, null);
                                    return null;
                                }
                                Map<String, Object> started = new HashMap<>();
                                started.put("status", "STARTED");
                                started.put("executionId", execution.getExecutionId());
                                if (runtimeRun != null) started.put("runtimeRunId", runtimeRun.id());
                                if (runtimeRun != null) {
                                    started.put("sequence", events.lastSequence(runtimeRun));
                                }
                                sink.next(started);
                                AtomicReference<Map<String, Object>> finalState =
                                        new AtomicReference<>();
                                Map<String, Object> graphInput =
                                        NodeActorContext.bind(actor,
                                                AgentExecutionLifecycle.withRuntime(
                                                        AgentExecutionLifecycle.withExecution(actorInput, execution),
                                                        runtimeRun));
                                AgentGraphCheckpointSaver saver = new AgentGraphCheckpointSaver(
                                        actor.tenantId(), execution.getExecutionId(),
                                        checkpointStore,
                                        callbacks.checkpointRecorder().recorder(actor, execution));
                                var compiled = StateGraphBuilder.fromGraph(agentVersion.getGraph())
                                        .pauseGate(callbacks.pauseGate().gate(actor, execution))
                                        .build(CompileConfig.builder().checkpointSaver(saver)
                                                .build());
                                RunnableConfig config = RunnableConfig.builder()
                                        .threadId(execution.getExecutionId())
                                        // langgraph4j 1.9 默认派发公共池会丢租户上下文且取消打不断；直跑保持原线程语义。
                                        .emitterExecutor(Runnable::run).build();
                                // 图已编译通过才读取全局超时：畸形图在编译处失败，不触碰同步执行器。
                                long globalTimeoutMs = agentExecutor.globalTimeoutMs();
                                checkGlobalTimeout(streamStartMs, globalTimeoutMs);
                                if (!checkExecutionActive(actor, execution)) {
                                    throw new AgentExecutionLifecycle.ExecutionCancelledException();
                                }
                                // 先写初始检查点，覆盖首个节点前就被暂停的缺口
                                saver.markInitial(config,
                                        agentVersion.getGraph().getStartNode(), graphInput);
                                // 节点流式增量（LLM token）即时转发：节点经 NodeDeltaSink
                                // 发布，这里落运行事件并推给客户端，不等节点结束。
                                NodeDeltaSink.bind(delta -> {
                                    boolean reasoning =
                                            "REASONING_DELTA".equals(delta.eventType());
                                    long sequence = events.append(runtimeRun,
                                            reasoning
                                                    ? AiRunEventType.MODEL_REASONING_DELTA
                                                    : AiRunEventType.MODEL_DELTA,
                                            JSONUtils.toJsonString(
                                                    Map.of("content", delta.content())));
                                    Map<String, Object> event = new HashMap<>();
                                    event.put("status", delta.eventType());
                                    event.put("executionId", execution.getExecutionId());
                                    if (delta.nodeId() != null) {
                                        event.put("node", delta.nodeId());
                                    }
                                    event.put("content", delta.content());
                                    if (sequence > 0) event.put("sequence", sequence);
                                    if (runtimeRun != null) {
                                        event.put("runtimeRunId", runtimeRun.id());
                                    }
                                    sink.next(event);
                                });
                                compiled.stream(GraphInput.args(graphInput), config)
                                        .forEach(
                                                nodeOutput -> {
                                                    checkGlobalTimeout(
                                                            streamStartMs, globalTimeoutMs);
                                                    if (!checkExecutionActive(actor, execution)) {
                                                        throw new AgentExecutionLifecycle.ExecutionCancelledException();
                                                    }
                                                    if (nodeOutput instanceof StreamingOutput<?> streaming) {
                                                        String chunk = streaming.chunk();
                                                        if (chunk != null && !chunk.isEmpty()) {
                                                            long sequence = events.append(runtimeRun,
                                                                    AiRunEventType.MODEL_DELTA,
                                                                    JSONUtils.toJsonString(
                                                                            Map.of("content", chunk)));
                                                            Map<String, Object> delta = new HashMap<>();
                                                            delta.put("status", "DELTA");
                                                            delta.put("executionId", execution.getExecutionId());
                                                            delta.put("content", chunk);
                                                            if (sequence > 0) delta.put("sequence", sequence);
                                                            if (runtimeRun != null) delta.put("runtimeRunId", runtimeRun.id());
                                                            sink.next(delta);
                                                        }
                                                        return;
                                                    }
                                                    Map<String, Object> stateData =
                                                            NodeActorContext.publicData(
                                                                    nodeOutput.state().data());
                                                    finalState.set(stateData);
                                                    events.append(
                                                            runtimeRun,
                                                            AiRunEventType.MODEL_DELTA,
                                                            JSONUtils.toJsonString(
                                                                    Map.of(
                                                                            "node",
                                                                            nodeOutput.node())));
                                                    if (!checkExecutionActive(actor, execution)) {
                                                        throw new AgentExecutionLifecycle.ExecutionCancelledException();
                                                    }
                                                    sink.next(
                                                            Map.of(
                                                                    "executionId",
                                                                    execution.getExecutionId(),
                                                                    "node",
                                                                    nodeOutput.node(),
                                                                    "state",
                                                                    stateData));
                                                });
                                if (!checkExecutionActive(actor, execution)) {
                                    throw new AgentExecutionLifecycle.ExecutionCancelledException();
                                }
                                Map<String, Object> output =
                                        finalState.get() == null ? Map.of() : finalState.get();
                                if (!execution.complete(output)) {
                                    stateStore.effective(actor, execution);
                                    if (execution.getStatus() == ExecutionStatus.PAUSED) {
                                        // 暂停在最后一个节点期间到达：保存最终结果检查点，
                                        // 恢复时直接返回结果，不重跑节点
                                        Checkpoint finalCheckpoint = new Checkpoint(
                                                actor.tenantId(),
                                                execution.getExecutionId(),
                                                "graph_final", output);
                                        checkpointStore.save(actor.tenantId(), finalCheckpoint);
                                        callbacks.checkpointRecorder().recorder(actor, execution)
                                                .accept(finalCheckpoint.getCheckpointId());
                                        sink.next(Map.of(
                                                "status", "PAUSED",
                                                "executionId", execution.getExecutionId()));
                                        sink.complete();
                                        return null;
                                    }
                                    throw new AgentExecutionLifecycle.ExecutionCancelledException();
                                }
                                emitStreamTerminal(
                                        actor, agentId, execution, runtimeRun, sink,
                                        completedEventPublicationAttempted, null, null);
                            } catch (AgentExecutionLifecycle.ExecutionCancelledException e) {
                                stateStore.effective(actor, execution);
                                if (execution.getStatus() == ExecutionStatus.PAUSED) {
                                    sink.next(Map.of(
                                            "status", "PAUSED",
                                            "executionId", execution.getExecutionId()));
                                    sink.complete();
                                } else if (execution.getStatus().isTerminal()) {
                                    emitStreamTerminal(
                                            actor, agentId, execution, runtimeRun, sink,
                                            completedEventPublicationAttempted, null, null);
                                } else {
                                    sink.complete();
                                }
                            } catch (Exception e) {
                                stateStore.effective(actor, execution);
                                if (execution.getStatus().isTerminal()) {
                                    emitStreamTerminal(
                                            actor, agentId, execution, runtimeRun, sink,
                                            completedEventPublicationAttempted, null, e);
                                    return null;
                                }
                                if (AgentExecutor.pauseRequested(e) != null
                                        || execution.getStatus() == ExecutionStatus.PAUSED) {
                                    // 人工暂停已在节点边界停下图执行，推 PAUSED 后关流，
                                    // 恢复走检查点续跑，不再挂着连接等
                                    execution.markPauseUnwinding();
                                    sink.next(Map.of(
                                            "status", "PAUSED",
                                            "executionId", execution.getExecutionId()));
                                    sink.complete();
                                    return null;
                                }
                                var approvalRequired = AgentExecutor.approvalRequired(e);
                                if (approvalRequired != null) {
                                    execution.refreshState();
                                    if (execution.isSuperseded()) {
                                        throw new AgentExecutionLifecycle.ExecutionCancelledException();
                                    }
                                    execution.pause();
                                    stateStore.save(actor, execution);
                                    stateStore.effective(actor, execution);
                                    if (execution.getStatus() == ExecutionStatus.PAUSED) {
                                        sink.next(Map.of(
                                                "status", "PAUSED",
                                                "executionId", execution.getExecutionId(),
                                                "approvalId", approvalRequired.approvalId()));
                                        sink.complete();
                                    } else {
                                        emitStreamTerminal(
                                                actor, agentId, execution, runtimeRun, sink,
                                                completedEventPublicationAttempted, null, e);
                                    }
                                    return null;
                                }
                                log.error(
                                        "Agent 流式执行失败: agentId={}, executionId={}",
                                        agentId,
                                        execution.getExecutionId(),
                                        e);
                                if (!execution.fail(FailureSummary.summarize(e))) {
                                    emitStreamTerminal(
                                            actor, agentId, execution, runtimeRun, sink,
                                            completedEventPublicationAttempted, null, e);
                                    return null;
                                }
                                try {
                                    stateStore.save(actor, execution);
                                    stateStore.effective(actor, execution);
                                    emitStreamTerminal(
                                            actor, agentId, execution, runtimeRun, sink,
                                            completedEventPublicationAttempted,
                                            ExecutionStatus.FAILED, e);
                                } catch (RuntimeException terminalFailure) {
                                    if (terminalFailure != e) terminalFailure.addSuppressed(e);
                                    sink.error(terminalFailure);
                                }
                            } finally {
                                NodeDeltaSink.clear();
                                executionWorkers.remove(
                                        execution.getExecutionId(), Thread.currentThread());
                                AgentCancellationLogContext.clear(Thread.currentThread());
                                stateStore.cleanup(actor, execution);
                            }
                            return null;
                        }));
        })
                .subscribeOn(Schedulers.boundedElastic());
    }

    /**
     * 保存并发出流式终态，终态判定与运行记录投影顺序保持不变。
     *
     * @param actor 当前操作者上下文
     * @param agentId Agent 标识
     * @param execution 当前执行
     * @param runtimeRun 关联的 AI 运行记录，可为空
     * @param sink 流式事件接收端
     * @param completedEventPublicationAttempted 完成事件是否已尝试发布的标记
     * @param requestedTerminal 调用方请求写入的终态，可为空
     * @param failure 导致终态的失败，可为空
     */
    private void emitStreamTerminal(
            ActorContext actor,
            String agentId,
            Execution execution,
            AiRun runtimeRun,
            reactor.core.publisher.FluxSink<Map<String, Object>> sink,
            AtomicBoolean completedEventPublicationAttempted,
            ExecutionStatus requestedTerminal,
            Throwable failure) {
        if (requestedTerminal != null && !execution.getStatus().isTerminal()) {
            switch (requestedTerminal) {
                case CANCELLED -> execution.cancel();
                case FAILED -> execution.fail(FailureSummary.summarize(failure));
                default -> throw new IllegalArgumentException("unsupported terminal status");
            }
        }
        Execution effective = stateStore.save(actor, execution);
        if (effective.isSuperseded()) {
            stateStore.cleanup(actor, effective);
            if (effective.getStatus().isTerminal()) {
                emitStreamTerminal(actor, agentId, effective, runtimeRun, sink,
                        completedEventPublicationAttempted, null, failure);
            } else {
                sink.complete();
            }
            return;
        }
        if (effective.getStatus().isTerminal()) {
            stateStore.effective(actor, effective);
        }
        if (effective.getStatus() == ExecutionStatus.PAUSED) {
            if (failure instanceof com.shiyu.ai.agent.contract.node.NodeApprovalRequiredException approval) {
                sink.next(Map.of(
                        "status", "PAUSED",
                        "executionId", execution.getExecutionId(),
                        "approvalId", approval.approvalId()));
                sink.complete();
                return;
            }
            if (!sink.isCancelled()) sink.error(failure == null
                    ? new IllegalStateException("agent execution is paused") : failure);
            return;
        }
        AiRun finishedRun = effective.getStatus().isTerminal()
                ? events.finishRun(runtimeRun, effective) : null;
        ExecutionStatus status = effective.getStatus();
        if (finishedRun != null) status = AgentExecutionStatusMapper.toExecutionStatus(finishedRun.status());
        if (finishedRun != null && status != effective.getStatus()) {
            AgentExecutionBO persisted = stateStore.persisted(actor, execution.getExecutionId());
            Execution authoritative = persisted == null ? effective : stateStore.rebuild(persisted);
            if (authoritative.getStatus() != status) {
                throw new IllegalStateException("execution and runtime terminal states differ");
            }
            effective.reconcile(authoritative);
        }
        if (status == ExecutionStatus.CANCELLED) {
            if (!sink.isCancelled()) sink.next(Map.of(
                    "status", "CANCELLED", "executionId", execution.getExecutionId()));
            sink.complete();
            return;
        }
        if (status == ExecutionStatus.COMPLETED) {
            Map<String, Object> output = effective.getOutput();
            Map<String, Object> completed = completedEvent(effective, output, runtimeRun);
            if (runtimeRun != null) completed.put("sequence", events.lastSequence(runtimeRun));
            if (!completedEventPublicationAttempted.get()) {
                events.publishCompleted(actor, effective, agentId, output);
                completedEventPublicationAttempted.set(true);
            }
            if (!sink.isCancelled()) sink.next(completed);
            sink.complete();
            return;
        }
        if (status == ExecutionStatus.FAILED) {
            if (requestedTerminal == ExecutionStatus.FAILED) {
                events.publishFailed(actor, effective, agentId);
            }
            if (!sink.isCancelled()) sink.error(failure == null
                    ? new IllegalStateException("agent execution failed") : failure);
            return;
        }
        if (!sink.isCancelled()) sink.error(failure == null
                ? new IllegalStateException("agent execution did not reach a terminal state")
                : failure);
    }

    /**
     * 组装流式完成事件，字段与原有对外格式保持一致。
     *
     * @param execution 已完成的执行
     * @param output 对外公开的执行输出
     * @param runtimeRun 关联的 AI 运行记录，可为空
     * @return 完成事件载荷
     */
    private Map<String, Object> completedEvent(
            Execution execution, Map<String, Object> output, AiRun runtimeRun) {
        Map<String, Object> completed = new HashMap<>();
        completed.put("status", "COMPLETED");
        completed.put("executionId", execution.getExecutionId());
        completed.put("output", output);
        if (runtimeRun != null) completed.put("runtimeRunId", runtimeRun.id());
        return completed;
    }

    /** 非阻塞检查执行是否还能继续产出：已终态或被其他 runtime 接管时返回 false。 */
    private boolean checkExecutionActive(ActorContext actor, Execution execution) {
        if (execution.isSuperseded()) return false;
        execution.setStateRefresh(() -> stateStore.effective(actor, execution));
        stateStore.effective(actor, execution);
        return !execution.getStatus().isTerminal() && !execution.isSuperseded();
    }

    /**
     * 流式执行超过全局超时（总耗时）时抛出，由流的异常分支转为执行失败。
     * 控制流信号：只在流内被翻译为终态，不面向调用方映射错误码。
     */
    static final class GlobalTimeoutException extends ControlFlowSignalException {
        @java.io.Serial private static final long serialVersionUID = 1L;

        GlobalTimeoutException(String message) {
            super("EXECUTION_GLOBAL_TIMEOUT", message);
        }
    }

    /** 检查流式执行是否超过全局超时；超时返回时不再继续产生费用。 */
    static void checkGlobalTimeout(long startMs, long timeoutMs) {
        if (timeoutMs > 0 && System.currentTimeMillis() - startMs > timeoutMs) {
            throw new GlobalTimeoutException("全局执行超时: " + timeoutMs + "ms");
        }
    }
}
