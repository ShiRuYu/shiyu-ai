package com.shiyu.ai.agent.implementation.runtime.service;

import com.shiyu.ai.agent.AgentDefinition;
import com.shiyu.ai.agent.AgentVersion;
import com.shiyu.ai.agent.contract.FailureSummary;
import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.agent.contract.node.NodeActorContext;
import com.shiyu.ai.agent.contract.node.NodeApprovalRequiredException;
import com.shiyu.ai.agent.contract.node.PauseRequestedException;
import com.shiyu.ai.agent.implementation.checkpoint.Checkpoint;
import com.shiyu.ai.agent.implementation.checkpoint.CheckpointStore;
import com.shiyu.ai.agent.implementation.checkpoint.AgentGraphCheckpointSaver;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.execution.NodeExecution;
import com.shiyu.ai.agent.implementation.graph.Graph;
import com.shiyu.ai.agent.implementation.graph.StateGraphBuilder;
import com.shiyu.ai.agent.contract.node.DefaultNodeExecutionPolicy;
import com.shiyu.ai.agent.contract.node.NodeExecutionPolicy;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeoutException;
import org.bsc.langgraph4j.CompileConfig;
import org.bsc.langgraph4j.GraphInput;
import org.bsc.langgraph4j.RunnableConfig;

/**
 * Agent 图执行器：把版本图编译后同步运行或从检查点续跑，受全局超时和与节点共用的
 * 重试/超时策略约束；执行中写初始与终态检查点，人工暂停或待审批信号在节点边界
 * 停下并保留检查点，已取消或被接管的执行不被终态覆盖。
 */
@Slf4j
public class AgentExecutor {

    /** 检查点存储，保存图状态快照供暂停恢复与审批续跑读取。 */
    private final CheckpointStore checkpointStore;
    /**
     * 节点与图执行共用的重试/超时策略，由装配层注入；直构造时取共享单例，
     * 与节点侧同一机制同一执行池。
     */
    private final NodeExecutionPolicy executionPolicy;
    /** 全局超时毫秒数：整次图执行从开始到结束的总耗时上限。 */
    private final long globalTimeoutMs;

    /**
     * 以默认策略与超时创建图执行器：全局超时 5 分钟。
     *
     * @param checkpointStore 检查点存储，执行时保存图状态快照，供暂停后恢复与审批续跑读取
     */
    public AgentExecutor(CheckpointStore checkpointStore) {
        this(checkpointStore, DefaultNodeExecutionPolicy.shared(), 300000L);
    }

    /**
     * 创建图执行器，重试/超时机制由注入的策略组件统一提供。
     *
     * @param checkpointStore 检查点存储，执行时保存图状态快照，供暂停后恢复与审批续跑读取
     * @param executionPolicy 与节点共用的重试/超时策略；为空时取共享单例
     * @param globalTimeoutMs 全局超时毫秒数，约束整次图执行总耗时
     */
    public AgentExecutor(
            CheckpointStore checkpointStore,
            NodeExecutionPolicy executionPolicy,
            long globalTimeoutMs) {
        this.checkpointStore = checkpointStore;
        this.executionPolicy =
                executionPolicy != null ? executionPolicy : DefaultNodeExecutionPolicy.shared();
        this.globalTimeoutMs = globalTimeoutMs;
    }

    /** 全局超时（毫秒）：整次图执行从开始到结束的总耗时上限。 */
    public long globalTimeoutMs() {
        return globalTimeoutMs;
    }

    /**
     * 在超时调度线程上执行一次图调用，并受全局超时约束。
     *
     * <p>调用方的租户上下文会被带到执行线程上；任务结束时清除残留中断标记，
     * 避免超时取消留下的中断状态污染调度线程池的下一次复用。
     */
    private Map<String, Object> invokeWithGlobalTimeout(
            Callable<Map<String, Object>> invoke) throws Exception {
        TenantId tenantId = TenantScope.current().orElse(null);
        return executionPolicy.executeWithTimeout(
                () -> {
                    TenantId previous = TenantScope.current().orElse(null);
                    if (tenantId == null) {
                        TenantScope.clear();
                    } else {
                        TenantScope.set(tenantId);
                    }
                    try {
                        return invoke.call();
                    } finally {
                        if (previous == null) {
                            TenantScope.clear();
                        } else {
                            TenantScope.set(previous);
                        }
                        Thread.interrupted();
                    }
                },
                globalTimeoutMs,
                () -> new TimeoutException("全局执行超时: " + globalTimeoutMs + "ms"));
    }

    /** 同步执行 Agent（使用 CompiledGraph.invoke） */
    public Execution executeAgent(
            TenantId tenantId,
            AgentDefinition definition,
            AgentVersion agentVersion,
            Map<String, Object> input,
            Execution execution) {
        return executeAgent(tenantId, definition, agentVersion, input, execution,
                ignored -> {});
    }

    /** 执行 Agent，并将每个已持久化的检查点记录到所属执行中。 */
    public Execution executeAgent(
            TenantId tenantId,
            AgentDefinition definition,
            AgentVersion agentVersion,
            Map<String, Object> input,
            Execution execution,
            Consumer<String> checkpointRecorded) {
        return executeAgent(tenantId, definition, agentVersion, input, execution,
                checkpointRecorded, null);
    }

    /**
     * 执行 Agent；人工暂停信号在节点边界生效，图真正停下并保留检查点等待恢复。
     *
     * @param pauseGate 人工暂停门，返回 true 时在下一节点入口停下；为空时不检查
     */
    public Execution executeAgent(
            TenantId tenantId,
            AgentDefinition definition,
            AgentVersion agentVersion,
            Map<String, Object> input,
            Execution execution,
            Consumer<String> checkpointRecorded,
            Supplier<Boolean> pauseGate) {
        if (execution.getStatus()
                == com.shiyu.ai.agent.implementation.execution.ExecutionStatus.PENDING) {
            execution.start();
        }
        log.info(
                "Agent 执行开始: agentIdPresent={}, executionIdPresent={}",
                definition.getAgentId() != null,
                execution.getExecutionId() != null);

        try {
            if (execution.getStatus().isTerminal() || execution.isSuperseded()) {
                return execution;
            }
            Graph graph = agentVersion.getGraph();
            if (graph == null) {
                throw new IllegalStateException("Agent 版本 graph 为空");
            }

            // 编译并执行图；先写初始检查点，覆盖首个节点前就被暂停的缺口
            AgentGraphCheckpointSaver saver = new AgentGraphCheckpointSaver(tenantId,
                    execution.getExecutionId(), checkpointStore, checkpointRecorded);
            var compiled = StateGraphBuilder.fromGraph(graph).pauseGate(pauseGate)
                    .build(CompileConfig.builder().checkpointSaver(saver).build());
            RunnableConfig config = RunnableConfig.builder()
                    .threadId(execution.getExecutionId())
                    // langgraph4j 1.9 默认把节点派发到公共池，会丢租户上下文且取消打不断；直跑保持原线程语义。
                    .emitterExecutor(Runnable::run).build();
            saver.markInitial(config, graph.getStartNode(), input);
            // invoke() 经检查点 tag 末条还原最终状态，tag 顺序/初始检查点会让同步结果
            // 只剩输入回显；invokeFinal 直接取最后一个节点输出状态，与流式路径一致。
            Map<String, Object> result = invokeWithGlobalTimeout(
                    () -> NodeActorContext.publicData(compiled
                            .invokeFinal(GraphInput.args(input), config).orElseThrow(() ->
                                    new IllegalStateException("Graph执行返回空结果"))
                            .state().data()));

            if (execution.getStatus()
                            == com.shiyu.ai.agent.implementation.execution.ExecutionStatus.CANCELLED
                    || execution.isSuperseded()) {
                return execution;
            }

            // 记录节点执行（从结果中提取）
            NodeExecution nodeExec = new NodeExecution("graph_exec", "COMPILED_GRAPH");
            nodeExec.setInput(NodeActorContext.publicData(input));
            nodeExec.start();
            nodeExec.complete(result);
            execution.addNodeExecution(nodeExec);

            // 保存检查点；暂停在最后一个节点期间到达时靠它恢复出最终结果
            Checkpoint finalCheckpoint = new Checkpoint(
                    tenantId, execution.getExecutionId(), "graph_final", result);
            checkpointStore.save(tenantId, finalCheckpoint);
            checkpointRecorded.accept(finalCheckpoint.getCheckpointId());

            if (execution.isSuperseded() && execution.shouldYieldAfterCheckpoint()) return execution;
            // 已暂停时 complete 不写终态，执行停在 PAUSED 等待恢复
            execution.complete(result);
            log.info(
                    "Agent 执行完成: agentIdPresent={}, executionIdPresent={}, duration={}ms",
                    definition.getAgentId() != null,
                    execution.getExecutionId() != null,
                    execution.getDurationMs());

        } catch (Exception e) {
            if (execution.getStatus()
                    == com.shiyu.ai.agent.implementation.execution.ExecutionStatus.CANCELLED) {
                return execution;
            }
            if (pauseRequested(e) != null) {
                execution.markPauseUnwinding();
                if (execution.getStatus() == com.shiyu.ai.agent.implementation.execution.ExecutionStatus.RUNNING) {
                    execution.pause();
                }
                return execution;
            }
            if (approvalRequired(e) != null) {
                if (execution.getStatus() == com.shiyu.ai.agent.implementation.execution.ExecutionStatus.RUNNING) {
                    execution.pause();
                }
                return execution;
            }
            execution.fail("执行异常: " + FailureSummary.summarize(e));
            log.error(
                    "Agent 执行异常: agentId={}, executionId={}",
                    definition.getAgentId(),
                    execution.getExecutionId(),
                    e);
        }

        return execution;
    }

    /** 从检查点恢复执行 */
    public Execution resumeFromCheckpoint(
            ActorContext actor,
            Execution execution,
            AgentDefinition definition,
            AgentVersion agentVersion,
            Checkpoint checkpoint) {
        return resumeFromCheckpoint(actor, execution, definition, agentVersion, checkpoint,
                ignored -> {});
    }

    /** 从检查点恢复执行，并记录后续节点产生的检查点。 */
    public Execution resumeFromCheckpoint(
            ActorContext actor,
            Execution execution,
            AgentDefinition definition,
            AgentVersion agentVersion,
            Checkpoint checkpoint,
            Consumer<String> checkpointRecorded) {
        return resumeFromCheckpoint(actor, execution, definition, agentVersion, checkpoint,
                checkpointRecorded, null);
    }

    public Execution resumeFromCheckpoint(
            ActorContext actor,
            Execution execution,
            AgentDefinition definition,
            AgentVersion agentVersion,
            Checkpoint checkpoint,
            Consumer<String> checkpointRecorded,
            AiRun runtimeRun) {
        return resumeFromCheckpoint(actor, execution, definition, agentVersion, checkpoint,
                checkpointRecorded, runtimeRun, null);
    }

    /** 从检查点续跑；续跑中再次收到人工暂停信号时同样在节点边界停下。 */
    public Execution resumeFromCheckpoint(
            ActorContext actor,
            Execution execution,
            AgentDefinition definition,
            AgentVersion agentVersion,
            Checkpoint checkpoint,
            Consumer<String> checkpointRecorded,
            AiRun runtimeRun,
            Supplier<Boolean> pauseGate) {
        log.info("从检查点恢复执行: executionIdPresent={}", execution.getExecutionId() != null);
        if (execution.getStatus()
                == com.shiyu.ai.agent.implementation.execution.ExecutionStatus.CANCELLED) {
            return execution;
        }

        try {
            if (checkpoint == null
                    || !actor.tenantId().equals(checkpoint.getTenantId())
                    || !execution.getExecutionId().equals(checkpoint.getExecutionId())) {
                throw new IllegalStateException("检查点与当前执行不匹配");
            }
            Map<String, Object> result;
            if ("graph_final".equals(checkpoint.getNodeId())) {
                result = NodeActorContext.publicData(checkpoint.getState());
            } else {
                if (checkpoint.getNextNodeId() == null || agentVersion.getGraph() == null) {
                    throw new IllegalStateException("检查点缺少下一节点或 Agent 图");
                }
                var compiled = StateGraphBuilder.fromGraph(agentVersion.getGraph())
                        .pauseGate(pauseGate)
                        .build(CompileConfig.builder().checkpointSaver(new AgentGraphCheckpointSaver(
                                actor.tenantId(), execution.getExecutionId(),
                                checkpointStore, checkpointRecorded)).build());
                RunnableConfig config = RunnableConfig.builder()
                        .threadId(execution.getExecutionId())
                        // 同上：直跑保持租户上下文与取消打断语义。
                        .emitterExecutor(Runnable::run)
                        .checkPointId(checkpoint.getCheckpointId()).build();
                result = invokeWithGlobalTimeout(
                        () -> NodeActorContext.publicData(compiled.invokeFinal(
                                GraphInput.resume(NodeActorContext.bind(actor,
                                        AgentExecutionLifecycle.withRuntime(
                                                AgentExecutionLifecycle.withExecution(Map.of(), execution),
                                                runtimeRun))), config)
                                .orElseThrow(() -> new IllegalStateException("图续跑返回空结果"))
                                .state().data()));
            }

            if (execution.isSuperseded()) return execution;
            // 暂停在最后一个节点期间到达时 complete 不写终态，停在 PAUSED 等待恢复
            execution.complete(result);
        } catch (Exception e) {
            if (execution.getStatus()
                    == com.shiyu.ai.agent.implementation.execution.ExecutionStatus.CANCELLED) {
                return execution;
            }
            if (pauseRequested(e) != null) {
                execution.markPauseUnwinding();
                if (execution.getStatus() == com.shiyu.ai.agent.implementation.execution.ExecutionStatus.RUNNING) {
                    execution.pause();
                }
                return execution;
            }
            if (approvalRequired(e) != null) {
                if (execution.getStatus() == com.shiyu.ai.agent.implementation.execution.ExecutionStatus.RUNNING) {
                    execution.pause();
                }
                return execution;
            }
            execution.fail("恢复执行异常: " + FailureSummary.summarize(e));
            log.error(
                    "Agent 恢复执行异常: agentId={}, executionId={}",
                    definition.getAgentId(),
                    execution.getExecutionId(),
                    e);
        }

        return execution;
    }

    static NodeApprovalRequiredException approvalRequired(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof NodeApprovalRequiredException pending) return pending;
        }
        return null;
    }

    static PauseRequestedException pauseRequested(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof PauseRequestedException paused) return paused;
        }
        return null;
    }
}
