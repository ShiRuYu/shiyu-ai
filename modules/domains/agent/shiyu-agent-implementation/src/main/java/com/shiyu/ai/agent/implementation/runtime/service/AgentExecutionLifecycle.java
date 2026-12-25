package com.shiyu.ai.agent.implementation.runtime.service;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntimeStateStore;

import com.shiyu.ai.agent.AgentDefinition;
import com.shiyu.ai.agent.AgentVersion;
import com.shiyu.ai.agent.contract.FailureSummary;
import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.agent.contract.node.NodeActorContext;
import com.shiyu.ai.agent.implementation.cache.AgentCacheManager;
import com.shiyu.ai.agent.implementation.cache.AgentLoader;
import com.shiyu.ai.agent.implementation.checkpoint.Checkpoint;
import com.shiyu.ai.agent.implementation.checkpoint.CheckpointStore;
import com.shiyu.ai.agent.implementation.checkpoint.AgentGraphCheckpointSaver;
import com.shiyu.ai.agent.implementation.runtime.model.ToolApproval;
import com.shiyu.ai.agent.implementation.runtime.model.ToolApprovalStatus;
import com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO;
import com.shiyu.ai.agent.implementation.execution.AgentExecutionStatusMapper;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.execution.ExecutionStatus;
import com.shiyu.ai.agent.implementation.lifecycle.AgentStateMachine;
import com.shiyu.ai.agent.implementation.port.repository.AgentExecutionRepository;
import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.error.ControlFlowSignalException;

import lombok.extern.slf4j.Slf4j;

import reactor.core.publisher.Flux;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.stream.Collectors;
import java.util.function.Consumer;
import java.util.function.Supplier;
import com.shiyu.ai.agent.contract.node.NodeFields;

/**
 * Agent 执行的生命周期编排：创建执行、解析定义与版本、启动运行记录，同步或流式
 * 驱动图执行，并处理暂停（工作线程在节点边界停下）、恢复（原地抢占或从检查点续跑，
 * 防双 worker）、取消与历史查询；执行状态以持久化为准，事件投影到 AI 运行记录。
 */
@Slf4j
final class AgentExecutionLifecycle {
    /** Agent 定义缓存，命中直接用、未命中经加载器回源。 */
    private final AgentCacheManager cacheManager;
    /** Agent 定义加载器，缓存未命中时按标识加载定义。 */
    private final AgentLoader agentLoader;
    /**
     * 执行仓储，表示当前对象中的对应属性。
     */
    private final AgentExecutionRepository executionRepository;
    /** 图执行器，真正编译并运行 Agent 版本图。 */
    private final AgentExecutor agentExecutor;
    /** 检查点存储，恢复时读取最近检查点续跑。 */
    private final CheckpointStore checkpointStore;
    /**
     * 状态存储，表示当前对象中的对应属性。
     */
    private final AgentRuntimeStateStore stateStore;
    /** 执行领域事件与 AI 运行记录投影的统一入口。 */
    private final AgentExecutionEventCoordinator events;
    /** 流式订阅、节点输出与终态事件编排器。 */
    private final AgentExecutionStreamOrchestrator streamOrchestrator;
    private final ToolApprovalService approvals;
    private final ConcurrentMap<String, Thread> executionWorkers = new ConcurrentHashMap<>();

    /** 恢复前等待旧工作线程退出的上限，超时拒绝恢复避免双 worker。 */
    private static final long WORKER_EXIT_WAIT_MS = 30_000L;

    AgentExecutionLifecycle(
            AgentCacheManager cacheManager,
            AgentLoader agentLoader,
            AgentExecutionRepository executionRepository,
            AgentExecutor agentExecutor,
            CheckpointStore checkpointStore,
            DomainEventPublisher eventPublisher,
            AgentRuntimeStateStore stateStore,
            AgentRuntimeEventBridge eventBridge,
            ToolApprovalService approvals) {
        this.cacheManager = cacheManager;
        this.agentLoader = agentLoader;
        this.executionRepository = executionRepository;
        this.agentExecutor = agentExecutor;
        this.checkpointStore = checkpointStore;
        this.stateStore = stateStore;
        this.events = new AgentExecutionEventCoordinator(eventPublisher, eventBridge);
        this.approvals = approvals;
        this.streamOrchestrator =
                new AgentExecutionStreamOrchestrator(
                        agentExecutor,
                        checkpointStore,
                        stateStore,
                        events,
                        executionWorkers,
                        new AgentExecutionStreamOrchestrator.Callbacks(
                                this::createExecution,
                                this::getAgentDefinition,
                                AgentExecutionLifecycle::requireVersion,
                                this::startExecution,
                                this::checkpointRecorder,
                                this::pauseGate));
    }

    Execution execute(
            ActorContext actor, String agentId, String version, Map<String, Object> input) {
        Map<String, Object> actorInput = withActor(actor, input);
        Execution execution = createExecution(actor, agentId, version, actorInput);
        AgentDefinition definition = getAgentDefinition(actor, agentId);
        AgentVersion agentVersion = requireVersion(definition, execution.getVersion());
        AiRun runtimeRun = startExecution(actor, agentId, actorInput, execution);

        Map<String, Object> graphInput =
                NodeActorContext.bind(actor,
                        withRuntime(withExecution(actorInput, execution), runtimeRun));
        Execution result;
        // 同步执行的调用线程也要登记为执行线程，否则 cancel() 中断不到它，
        // 节点会在后台继续跑完（并继续产生费用），直到节点自身超时。
        executionWorkers.put(execution.getExecutionId(), Thread.currentThread());
        try {
            result =
                    agentExecutor.executeAgent(
                            actor.tenantId(), definition, agentVersion, graphInput, execution,
                            checkpointRecorder(actor, execution),
                            pauseGate(actor, execution));
            result = stateStore.save(actor, result);
        } catch (Exception e) {
            if (execution.getStatus() == ExecutionStatus.COMPLETED) {
                // 先重试完成态写入；重载活动态会覆盖本地结果，使其无法重试。
                try {
                    result = stateStore.save(actor, execution);
                } catch (RuntimeException retryFailure) {
                    if (retryFailure != e) e.addSuppressed(retryFailure);
                    stateStore.cleanup(actor, execution);
                    throw e;
                }
            } else {
                stateStore.effective(actor, execution);
                if (execution.getStatus() == ExecutionStatus.CANCELLED) {
                    result = execution;
                } else if (execution.getStatus() == ExecutionStatus.COMPLETED) {
                    result = stateStore.save(actor, execution);
                } else {
                    boolean failed = execution.fail(FailureSummary.summarize(e));
                    try {
                        result = stateStore.save(actor, execution);
                        stateStore.effective(actor, result);
                    } catch (RuntimeException cleanupFailure) {
                        suppressDistinct(e, cleanupFailure);
                        result = execution;
                    }
                    AiRun finishedRun = null;
                    try {
                        if (result.getStatus().isTerminal()) {
                            finishedRun = events.finishRun(runtimeRun, result);
                        }
                    } catch (RuntimeException cleanupFailure) {
                        suppressDistinct(e, cleanupFailure);
                    }
                    if (failed && result.getStatus() == ExecutionStatus.FAILED
                            && (finishedRun == null
                                    || finishedRun.status() == AiRunStatus.FAILED)) {
                        try {
                            events.publishFailed(actor, result, agentId);
                        } catch (RuntimeException cleanupFailure) {
                            suppressDistinct(e, cleanupFailure);
                        }
                    }
                    try {
                        stateStore.cleanup(actor, result);
                    } catch (RuntimeException cleanupFailure) {
                        suppressDistinct(e, cleanupFailure);
                    }
                    throw e;
                }
            }
        } finally {
            executionWorkers.remove(execution.getExecutionId(), Thread.currentThread());
        }
        try {
            AiRun finishedRun = result.getStatus() == ExecutionStatus.PAUSED
                    ? null : events.finishRun(runtimeRun, result);
            boolean runtimeStatusMatches = finishedRun == null
                    || finishedRun.status()
                            == AgentExecutionStatusMapper.toRuntimeStatus(result.getStatus());
            if (!runtimeStatusMatches && finishedRun != null) {
                ExecutionStatus persistedRuntimeStatus =
                        AgentExecutionStatusMapper.toExecutionStatus(finishedRun.status());
                AgentExecutionBO persisted = stateStore.persisted(actor, result.getExecutionId());
                Execution authoritative = persisted == null ? result : stateStore.rebuild(persisted);
                if (!authoritative.getStatus().isTerminal()) {
                    authoritative = result;
                }
                if (authoritative.getStatus() != persistedRuntimeStatus) {
                    throw new IllegalStateException("execution and runtime terminal states differ");
                }
                result.reconcile(authoritative);
            }
            if (runtimeStatusMatches && result.getStatus() == ExecutionStatus.COMPLETED) {
                events.publishCompleted(actor, result, agentId, result.getOutput());
            } else if (runtimeStatusMatches && result.getStatus() == ExecutionStatus.FAILED) {
                events.publishFailed(actor, result, agentId);
            }
        } catch (RuntimeException failure) {
            try {
                stateStore.cleanup(actor, result);
            } catch (RuntimeException cleanupFailure) {
                suppressDistinct(failure, cleanupFailure);
            }
            throw failure;
        }
        stateStore.cleanup(actor, result);
        return result;
    }

    Flux<Map<String, Object>> executeStream(
            ActorContext actor, String agentId, String version, Map<String, Object> input) {
        return streamOrchestrator.executeStream(actor, agentId, version, input);
    }

    /**
     * 人工暂停：信号以库为准，CAS 落库 RUNNING→PAUSED 后立即返回，
     * 工作线程在下一节点边界真正停下。本地没有活跃实例但库里仍在运行时
     * （其他实例在跑）同样能翻 PAUSED；不存在或已终态抛错。
     */
    void pause(ActorContext actor, String executionId) {
        Execution active = stateStore.active(executionId);
        if (active != null) {
            stateStore.ensureAccessible(actor, active);
            synchronized (active) {
                stateStore.effective(actor, active);
                if (active.getStatus().isTerminal() || active.isSuperseded()) {
                    // 保留区里的副本已被其他实例推进到终态或接管，库为准并清掉副本
                    stateStore.evict(active);
                }
                AgentStateMachine.transition(active.getStatus(), ExecutionStatus.PAUSED);
                active.pause();
                stateStore.save(actor, active);
                if (active.getStatus() != ExecutionStatus.PAUSED) {
                    throw new IllegalStateException("执行实例不存在或已结束: " + executionId);
                }
            }
            return;
        }
        AgentExecutionBO persisted = stateStore.persisted(actor, executionId);
        if (persisted == null) {
            throw new IllegalStateException("执行实例不存在或已结束: " + executionId);
        }
        Execution execution = stateStore.rebuild(persisted);
        stateStore.ensureAccessible(actor, execution);
        AgentStateMachine.transition(execution.getStatus(), ExecutionStatus.PAUSED);
        execution.pause();
        stateStore.save(actor, execution);
        if (execution.getStatus() != ExecutionStatus.PAUSED) {
            throw new IllegalStateException("执行实例不存在或已结束: " + executionId);
        }
    }

    /**
     * 恢复暂停的执行。工作线程还没停下时抢占成功后清暂停信号原地继续；
     * 线程已停下或正在 unwind 时等它退出，再从检查点续跑，避免双 worker。
     */
    Execution resume(ActorContext actor, String executionId) {
        Execution active = stateStore.active(executionId);
        if (active != null) {
            stateStore.ensureAccessible(actor, active);
            synchronized (active) {
                stateStore.effective(actor, active);
                if (active.getStatus() != ExecutionStatus.PAUSED) {
                    // 内存副本与库不一致时以库为准：已被其他实例恢复或推进终态，
                    // 清掉本地副本后拒绝，绝不双跑
                    stateStore.evict(active);
                    throw new IllegalStateException("执行未处于可恢复的暂停状态");
                }
                Checkpoint latest =
                        checkpointStore.loadByExecutionId(actor.tenantId(), executionId);
                Thread worker = executionWorkers.get(executionId);
                boolean workerAlive = worker != null && worker.isAlive()
                        && worker != Thread.currentThread();
                if (!AgentGraphCheckpointSaver.isApprovalPending(latest)
                        && workerAlive && !active.isPauseUnwinding()) {
                    if (tryResumeInPlace(actor, active)) {
                        return active;
                    }
                    // 抢占失败先刷新状态重试一次，仍失败再走检查点路径或报错
                    stateStore.effective(actor, active);
                    if (active.getStatus() == ExecutionStatus.PAUSED
                            && !active.isPauseUnwinding()
                            && tryResumeInPlace(actor, active)) {
                        return active;
                    }
                    if (active.getStatus() != ExecutionStatus.PAUSED) {
                        throw new IllegalStateException("执行已被其他请求恢复或状态已变化");
                    }
                }
            }
            awaitWorkerExit(executionId);
            return resumeFromCheckpoint(actor, active);
        }
        AgentExecutionBO execBO = stateStore.persisted(actor, executionId);
        if (execBO == null) throw new IllegalStateException("执行实例不存在: " + executionId);
        Execution execution = stateStore.rebuild(execBO);
        stateStore.ensureAccessible(actor, execution);
        return resumeFromCheckpoint(actor, execution);
    }

    /** 原子抢占暂停执行并清暂停信号，工作线程在节点边界看到 RUNNING 后继续。 */
    private boolean tryResumeInPlace(ActorContext actor, Execution execution) {
        if (!stateStore.claimPausedForResume(actor, execution)) return false;
        execution.claimForLocalResume();
        execution.resume();
        return true;
    }

    /**
     * 有界等待旧工作线程退出注册表；超时仍未退出则拒绝恢复，避免双 worker 重跑节点。
     * 流式工作线程来自 boundedElastic 线程池，任务结束只注销注册表、线程本身不死，
     * 因此等待的是注销而不是线程终止。
     */
    private void awaitWorkerExit(String executionId) {
        Thread worker = executionWorkers.get(executionId);
        if (worker == null || worker == Thread.currentThread()) return;
        long deadline = System.nanoTime()
                + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(WORKER_EXIT_WAIT_MS);
        try {
            while (executionWorkers.get(executionId) == worker && worker.isAlive()) {
                long remainingMs = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(
                        deadline - System.nanoTime());
                if (remainingMs <= 0) break;
                Thread.sleep(Math.min(remainingMs, 10));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待执行线程退出被中断: " + executionId, e);
        }
        if (executionWorkers.get(executionId) == worker && worker.isAlive()) {
            throw new IllegalStateException("执行仍在停止中，请稍后重试恢复: " + executionId);
        }
    }

    private Execution resumeFromCheckpoint(ActorContext actor, Execution execution) {
        AgentStateMachine.transition(execution.getStatus(), ExecutionStatus.RUNNING);
        Checkpoint checkpoint = checkpointStore.loadByExecutionId(
                actor.tenantId(), execution.getExecutionId());
        if (checkpoint == null) {
            throw new IllegalStateException("无可恢复检查点，拒绝重跑已执行节点");
        }
        if (!actor.tenantId().equals(checkpoint.getTenantId())
                || !execution.getExecutionId().equals(checkpoint.getExecutionId())) {
            throw new IllegalStateException("检查点与当前执行不匹配");
        }
        if (AgentGraphCheckpointSaver.isStartedMarker(checkpoint)) {
            throw new IllegalStateException("节点可能已执行但结果检查点未保存，拒绝重复副作用");
        }
        if (AgentGraphCheckpointSaver.requiresManualRecovery(checkpoint)) {
            throw new IllegalStateException("图状态含无法无损恢复的值，拒绝自动续跑");
        }
        if (execution.getLastCheckpointId() != null
                && !execution.getLastCheckpointId().equals(checkpoint.getCheckpointId())) {
            throw new IllegalStateException("执行记录中的检查点不是最新检查点，拒绝回放");
        }
        if (!"graph_final".equals(checkpoint.getNodeId())
                && checkpoint.getNextNodeId() == null) {
            throw new IllegalStateException("旧格式中间检查点缺少下一节点，拒绝重跑");
        }
        AiRun runtimeRun = events.executionRun(actor, execution.getExecutionId());
        if (AgentGraphCheckpointSaver.isApprovalPending(checkpoint)) {
            if (approvals == null || runtimeRun == null) {
                throw new IllegalStateException("审批恢复缺少运行记录或审批服务");
            }
            String approvalId = String.valueOf(checkpoint.getState().get(
                    AgentGraphCheckpointSaver.APPROVAL_ID_KEY));
            ToolApproval approval = approvals.require(approvalId, actor.tenantId(),
                    actor.userId().value());
            if (approval.status() != ToolApprovalStatus.APPROVED
                    || !runtimeRun.id().equals(approval.runId())) {
                throw new IllegalStateException("工具审批尚未通过或不属于当前执行");
            }
        }
        AgentDefinition definition = getAgentDefinition(actor, execution.getAgentId());
        AgentVersion agentVersion = definition.getVersion(execution.getVersion());
        if (agentVersion == null || agentVersion.getGraph() == null) {
            throw new IllegalStateException("检查点对应的 Agent 版本图不存在");
        }
        if (!stateStore.claimPausedForResume(actor, execution)) {
            throw new IllegalStateException("执行已被其他请求恢复或状态已变化");
        }
        execution.claimForLocalResume();
        execution.resume();
        stateStore.put(execution);
        // 续跑的调用线程同样登记为执行线程，使取消能中断它。
        executionWorkers.put(execution.getExecutionId(), Thread.currentThread());
        Execution result;
        try {
            result = agentExecutor.resumeFromCheckpoint(
                    actor, execution, definition, agentVersion, checkpoint,
                    checkpointRecorder(actor, execution), runtimeRun,
                    pauseGate(actor, execution));
        } finally {
            executionWorkers.remove(execution.getExecutionId(), Thread.currentThread());
        }
        result = stateStore.save(actor, result);
        if (result.getStatus().isTerminal()) {
            AiRun finishedRun = events.finishRun(runtimeRun, result);
            if (finishedRun == null || finishedRun.status()
                            == AgentExecutionStatusMapper.toRuntimeStatus(result.getStatus())) {
                if (result.getStatus() == ExecutionStatus.COMPLETED) {
                    events.publishCompleted(actor, result, result.getAgentId(), result.getOutput());
                } else if (result.getStatus() == ExecutionStatus.FAILED) {
                    events.publishFailed(actor, result, result.getAgentId());
                }
            } else {
                AgentExecutionBO persisted = stateStore.persisted(actor, result.getExecutionId());
                Execution authoritative = persisted == null ? result : stateStore.rebuild(persisted);
                ExecutionStatus runtimeWon =
                        AgentExecutionStatusMapper.toExecutionStatus(finishedRun.status());
                if (authoritative.getStatus() != runtimeWon) {
                    throw new IllegalStateException("execution and runtime terminal states differ");
                }
                result.reconcile(authoritative);
            }
        }
        stateStore.cleanup(actor, result);
        return result;
    }

    Execution cancel(ActorContext actor, String executionId) {
        Execution execution = stateStore.active(executionId);
        boolean persistedOnly = execution == null;
        if (execution == null) {
            AgentExecutionBO execBO = stateStore.persisted(actor, executionId);
            if (execBO == null) throw new IllegalStateException("执行实例不存在: " + executionId);
            execution = stateStore.rebuild(execBO);
        }
        stateStore.ensureAccessible(actor, execution);
        boolean approvalPaused = execution.getStatus() == ExecutionStatus.PAUSED
                && AgentGraphCheckpointSaver.isApprovalPending(
                        checkpointStore.loadByExecutionId(actor.tenantId(), executionId));
        RuntimeException persistenceFailure = null;
        boolean cancellationRequested = false;
        boolean noWorkerExpected;
        synchronized (execution) {
            stateStore.effective(actor, execution);
            // 暂停保留区里的副本没有工作线程，取消后必须立即离开注册表；
            // 已终态的陈旧副本同理。暂停信号刚落库、工作线程还在 unwind 时
            // 仍有 worker，清理等它 finally，避免删掉正在写的检查点。
            Thread worker = executionWorkers.get(executionId);
            boolean workerAlive = worker != null && worker.isAlive()
                    && worker != Thread.currentThread();
            noWorkerExpected = persistedOnly || approvalPaused
                    || (execution.getStatus() == ExecutionStatus.PAUSED && !workerAlive)
                    || execution.getStatus().isTerminal();
            if (!execution.getStatus().isTerminal()) {
                AgentStateMachine.transition(execution.getStatus(), ExecutionStatus.CANCELLED);
                cancellationRequested = execution.cancel();
                if (cancellationRequested) {
                    try {
                        stateStore.save(actor, execution);
                    } catch (RuntimeException failure) {
                        persistenceFailure = failure;
                    }
                }
            }
        }
        if (cancellationRequested || execution.getStatus() == ExecutionStatus.CANCELLED) {
            executionWorkers.computeIfPresent(
                    executionId,
                    (id, worker) -> {
                        AgentCancellationLogContext.mark(worker);
                        worker.interrupt();
                        return worker;
                    });
        }
        if (execution.getStatus() == ExecutionStatus.CANCELLED && persistenceFailure == null) {
            try {
                events.finishRun(events.executionRun(actor, executionId), execution);
            } finally {
                if (noWorkerExpected) stateStore.cleanup(actor, execution);
            }
        }
        if (persistenceFailure != null) {
            if (noWorkerExpected) stateStore.cleanup(actor, execution);
            throw persistenceFailure;
        }
        return execution;
    }

    ExecutionStatus getStatus(ActorContext actor, String executionId) {
        Execution active = stateStore.active(executionId);
        if (active != null) {
            synchronized (active) {
                stateStore.ensureAccessible(actor, active);
                stateStore.effective(actor, active);
                if (active.getStatus().isTerminal() || active.isSuperseded()) {
                    stateStore.evict(active);
                }
                return active.getStatus();
            }
        }
        AgentExecutionBO execBO = stateStore.persisted(actor, executionId);
        if (execBO == null) return null;
        stateStore.ensureAccessible(actor, stateStore.rebuild(execBO));
        return AgentRuntimeStateStore.resolveStatus(execBO);
    }

    Execution getExecution(ActorContext actor, String executionId) {
        Execution active = stateStore.active(executionId);
        if (active != null) {
            synchronized (active) {
                stateStore.ensureAccessible(actor, active);
                stateStore.effective(actor, active);
                if (active.getStatus().isTerminal() || active.isSuperseded()) {
                    stateStore.evict(active);
                }
                return active;
            }
        }
        AgentExecutionBO execBO = stateStore.persisted(actor, executionId);
        if (execBO == null) return null;
        Execution execution = stateStore.rebuild(execBO);
        stateStore.ensureAccessible(actor, execution);
        return execution;
    }

    List<Execution> getHistory(ActorContext actor, String agentId, int limit) {
        int boundedLimit = Math.max(1, Math.min(limit, 100));
        List<AgentExecutionBO> records = actor.platformAdmin()
                ? executionRepository.selectByAgentId(actor.tenantId(), agentId, boundedLimit)
                : executionRepository.selectByAgentIdAndUserId(
                        actor.tenantId(), agentId, actor.userId().value(), boundedLimit);
        return records
                .stream()
                .map(stateStore::rebuild)
                .collect(Collectors.toList());
    }

    List<Execution> getUserHistory(ActorContext actor, Long userId, int limit) {
        if (userId == null || (!actor.platformAdmin() && actor.userId().value() != userId)) {
            throw new IllegalStateException("执行历史不存在");
        }
        int boundedLimit = Math.max(1, Math.min(limit, 100));
        return executionRepository
                .selectByUserId(actor.tenantId(), userId, boundedLimit)
                .stream()
                .filter(bo -> Long.valueOf(userId).equals(bo.getUserId()))
                .limit(boundedLimit)
                .map(stateStore::rebuild)
                .collect(Collectors.toList());
    }

    Execution createExecution(
            ActorContext actor, String agentId, String version, Map<String, Object> input) {
        AgentDefinition definition = getAgentDefinition(actor, agentId);
        String resolvedVersion = version != null && !version.isBlank()
                ? version : definition.getCurrentVersion();
        Execution execution = new Execution(agentId, resolvedVersion, input);
        if (input != null) {
            Object userId = input.get("userId");
            if (userId instanceof Number number) execution.setUserId(number.longValue());
            else if (userId instanceof String value && !value.isBlank()) {
                try {
                    execution.setUserId(Long.parseLong(value));
                } catch (NumberFormatException ignored) {
                    log.warn("Ignoring non-numeric execution userId: {}", value);
                }
            }
            Object sessionId = input.get("sessionId");
            if (sessionId != null) execution.setSessionId(String.valueOf(sessionId));
        }
        return execution;
    }

    AgentDefinition getAgentDefinition(ActorContext actor, String agentId) {
        AgentDefinition definition = cacheManager.getOrLoad(actor, agentId, agentLoader);
        if (definition == null) throw new IllegalStateException("Agent 定义不存在: " + agentId);
        return definition;
    }

    private static AgentVersion requireVersion(AgentDefinition definition, String version) {
        AgentVersion agentVersion = definition.getVersion(version);
        if (agentVersion == null || agentVersion.getGraph() == null) {
            throw new IllegalArgumentException("Agent 版本图不存在: " + version);
        }
        return agentVersion;
    }

    private void beginExecution(ActorContext actor, Execution execution) {
        synchronized (execution) {
            execution.start();
            stateStore.put(execution);
            stateStore.save(actor, execution);
        }
    }

    private AiRun startExecution(
            ActorContext actor,
            String agentId,
            Map<String, Object> actorInput,
            Execution execution) {
        AiRun runtimeRun = null;
        try {
            execution.setStateRefresh(() -> stateStore.effective(actor, execution));
            beginExecution(actor, execution);
            runtimeRun = events.startRun(execution, actorInput);
            events.publishStarted(actor, execution, agentId, actorInput);
            return runtimeRun;
        } catch (RuntimeException failure) {
            execution.refreshState();
            boolean failed = execution.fail(FailureSummary.summarize(failure));
            try {
                stateStore.save(actor, execution);
            } catch (RuntimeException cleanupFailure) {
                suppressDistinct(failure, cleanupFailure);
            }
            execution.refreshState();
            try {
                events.finishRun(runtimeRun, execution);
            } catch (RuntimeException cleanupFailure) {
                suppressDistinct(failure, cleanupFailure);
            }
            if (failed && execution.getStatus() == ExecutionStatus.FAILED) {
                try {
                    events.publishFailed(actor, execution, agentId);
                } catch (RuntimeException cleanupFailure) {
                    suppressDistinct(failure, cleanupFailure);
                }
            }
            try {
                stateStore.cleanup(actor, execution);
            } catch (RuntimeException cleanupFailure) {
                suppressDistinct(failure, cleanupFailure);
            }
            throw failure;
        }
    }

    /** 保留清理异常，同时避免同一个异常实例被添加为自己的附加异常。 */
    private static void suppressDistinct(Exception failure, RuntimeException cleanupFailure) {
        if (cleanupFailure != failure) {
            failure.addSuppressed(cleanupFailure);
        }
    }

    /**
     * 人工暂停门：先查本地暂停标志，未置位再刷新权威状态查库里是否已暂停。
     * 命中时先标记 unwind 再返回 true，与恢复的原地继续互斥，避免双 worker。
     */
    private Supplier<Boolean> pauseGate(ActorContext actor, Execution execution) {
        return () -> {
            synchronized (execution) {
                if (!execution.isPauseRequested()) {
                    stateStore.effective(actor, execution);
                }
                if (execution.isPauseRequested()
                        || execution.getStatus() == ExecutionStatus.PAUSED) {
                    execution.markPauseUnwinding();
                    return true;
                }
                return false;
            }
        };
    }

    private Consumer<String> checkpointRecorder(ActorContext actor, Execution execution) {
        return checkpointId -> {
            execution.checkCurrentOwnership();
            synchronized (execution) {
                stateStore.recordCheckpoint(actor, execution, checkpointId);
                if (execution.getStatus() == ExecutionStatus.PAUSED) {
                    // 暂停信号已到达：补记标志，下一节点入口由暂停门停下，
                    // 当前检查点指针已推进，恢复从下一节点续跑
                    execution.markPauseRequested();
                    return;
                }
                if (execution.getStatus() != ExecutionStatus.RUNNING
                        || execution.isSuperseded()) {
                    stateStore.effective(actor, execution);
                    throw new ExecutionCancelledException();
                }
            }
        };
    }

    static Map<String, Object> withActor(ActorContext actor, Map<String, Object> input) {
        Map<String, Object> actorInput =
                input == null ? new HashMap<>() : new HashMap<>(input);
        actorInput.remove(NodeActorContext.KEY);
        actorInput.put(NodeFields.FieldKey.TENANT_ID.key(), actor.tenantId().value());
        actorInput.put(NodeFields.FieldKey.USER_ID.key(), actor.userId().value());
        return actorInput;
    }

    static Map<String, Object> withVersion(Map<String, Object> input, String version) {
        Map<String, Object> graphInput = input == null ? new HashMap<>() : new HashMap<>(input);
        graphInput.put(NodeFields.FieldKey.VERSION.key(), version);
        return graphInput;
    }

    /**
     * 绑定已授权的 Agent 身份，供每条节点历史记录使用。
     *
     * @param input 调用方提供的图输入
     * @param execution 已授权的执行，其身份信息会覆盖调用方输入
     * @return 包含所选 Agent 身份和版本的图输入
     */
    static Map<String, Object> withExecution(Map<String, Object> input, Execution execution) {
        Map<String, Object> graphInput = withVersion(input, execution.getVersion());
        graphInput.put(NodeFields.FieldKey.AGENT_ID.key(), execution.getAgentId());
        return graphInput;
    }

    static Map<String, Object> withRuntime(Map<String, Object> input, AiRun run) {
        if (run != null) input.put(NodeFields.FieldKey.AI_RUN_ID.key(), run.id());
        return input;
    }

    /**
     * 取消信号：检查点记录或流式推进发现执行已取消、被接管或不再运行时抛出，
     * 中断当前图推进，由上层按已取消或已终态收尾，不再写新状态。
     */
    static final class ExecutionCancelledException extends ControlFlowSignalException {
        @java.io.Serial private static final long serialVersionUID = 1L;

        ExecutionCancelledException() {
            super("EXECUTION_CANCELLED", null);
        }
    }

}
