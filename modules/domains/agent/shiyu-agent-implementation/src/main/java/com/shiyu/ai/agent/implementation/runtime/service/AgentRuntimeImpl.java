package com.shiyu.ai.agent.implementation.runtime.service;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntime;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntimeStateStore;

import com.shiyu.ai.agent.AgentDefinition;
import com.shiyu.ai.agent.contract.node.NodeExecutionPolicy;
import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.agent.implementation.cache.AgentCacheManager;
import com.shiyu.ai.agent.implementation.cache.AgentLoader;
import com.shiyu.ai.agent.implementation.checkpoint.CheckpointStore;
import com.shiyu.ai.agent.implementation.checkpoint.DbCheckpointStore;
import com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.execution.ExecutionStatus;
import com.shiyu.ai.agent.implementation.port.repository.AgentCheckpointRepository;
import com.shiyu.ai.agent.implementation.port.repository.AgentExecutionRepository;
import com.shiyu.ai.common.event.api.DomainEventPublisher;
import com.shiyu.ai.kernel.context.ActorContext;

import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

/**
 * AgentRuntime 入口实现：组装图执行器、执行状态存储、运行事件桥与生命周期服务，
 * 执行、暂停、恢复、取消与历史查询均委托生命周期服务处理。
 */
public class AgentRuntimeImpl implements AgentRuntime {
    /** 图执行器，传入生命周期服务按节点图同步执行 Agent。 */
    private final AgentExecutor agentExecutor;
    /** 执行状态存储，管理活跃/暂停实例与持久化状态对齐。 */
    private final AgentRuntimeStateStore stateStore;
    /** 运行事件桥，把执行生命周期同步到 AI Run 事件与用量记录。 */
    private final AgentRuntimeEventBridge eventBridge;
    /** 生命周期服务，实际承担执行、暂停、恢复、取消与历史查询。 */
    private final AgentExecutionLifecycle lifecycle;

    /**
     * 不带 AI 运行记录的便捷构造：runtime 传空，其余同完整构造。
     *
     * @param cacheManager 按租户缓存 Agent 定义
     * @param agentLoader 从数据库加载已发布 Agent 版本
     * @param executionRepository 持久化执行状态
     * @param checkpointRepository 持久化图检查点
     * @param eventPublisher 发布执行生命周期事件
     */
    public AgentRuntimeImpl(
            AgentCacheManager cacheManager,
            AgentLoader agentLoader,
            AgentExecutionRepository executionRepository,
            AgentCheckpointRepository checkpointRepository,
            DomainEventPublisher eventPublisher) {
        this(
                cacheManager,
                agentLoader,
                executionRepository,
                checkpointRepository,
                eventPublisher,
                null);
    }

    /**
     * 带 AI 运行记录、不带工具审批的便捷构造：approvals 传空，其余同完整构造。
     *
     * @param cacheManager 按租户缓存 Agent 定义
     * @param agentLoader 从数据库加载已发布 Agent 版本
     * @param executionRepository 持久化执行状态
     * @param checkpointRepository 持久化图检查点
     * @param eventPublisher 发布执行生命周期事件
     * @param runtime 记录 AI 运行事件与用量
     */
    public AgentRuntimeImpl(
            AgentCacheManager cacheManager,
            AgentLoader agentLoader,
            AgentExecutionRepository executionRepository,
            AgentCheckpointRepository checkpointRepository,
            DomainEventPublisher eventPublisher,
            AiRuntimeService runtime) {
        this(cacheManager, agentLoader, executionRepository, checkpointRepository,
                eventPublisher, runtime, null);
    }

    public AgentRuntimeImpl(
            AgentCacheManager cacheManager,
            AgentLoader agentLoader,
            AgentExecutionRepository executionRepository,
            AgentCheckpointRepository checkpointRepository,
            DomainEventPublisher eventPublisher,
            AiRuntimeService runtime,
            ToolApprovalService approvals) {
        this(cacheManager, agentLoader, executionRepository, checkpointRepository,
                eventPublisher, runtime, approvals, null);
    }

    /**
     * 创建 Agent 运行时并注入节点与图共用的重试/超时策略。
     *
     * @param cacheManager 按租户缓存 Agent 定义
     * @param agentLoader 从数据库加载已发布 Agent 版本
     * @param executionRepository 持久化执行状态
     * @param checkpointRepository 持久化图检查点
     * @param eventPublisher 发布执行生命周期事件
     * @param runtime 记录 AI 运行事件与用量
     * @param approvals 管理高风险工具审批
     * @param executionPolicy 重试/超时策略；为空时图执行器取共享单例
     */
    public AgentRuntimeImpl(
            AgentCacheManager cacheManager,
            AgentLoader agentLoader,
            AgentExecutionRepository executionRepository,
            AgentCheckpointRepository checkpointRepository,
            DomainEventPublisher eventPublisher,
            AiRuntimeService runtime,
            ToolApprovalService approvals,
            NodeExecutionPolicy executionPolicy) {
        this(cacheManager, agentLoader, executionRepository, checkpointRepository,
                eventPublisher, runtime, approvals, executionPolicy, null,
                AgentRuntimeStateStore.DEFAULT_PAUSED_RETENTION_MAX);
    }

    /**
     * 创建 Agent 运行时并指定暂停执行的内存保留策略。
     *
     * @param cacheManager 按租户缓存 Agent 定义
     * @param agentLoader 从数据库加载已发布 Agent 版本
     * @param executionRepository 持久化执行状态
     * @param checkpointRepository 持久化图检查点
     * @param eventPublisher 发布执行生命周期事件
     * @param runtime 记录 AI 运行事件与用量
     * @param approvals 管理高风险工具审批
     * @param executionPolicy 重试/超时策略；为空时图执行器取共享单例
     * @param pausedRetention 暂停实例内存保留时长；为空取默认 30 分钟，非正关闭保留
     * @param pausedRetentionMax 保留区容量上限；非正关闭保留
     */
    public AgentRuntimeImpl(
            AgentCacheManager cacheManager,
            AgentLoader agentLoader,
            AgentExecutionRepository executionRepository,
            AgentCheckpointRepository checkpointRepository,
            DomainEventPublisher eventPublisher,
            AiRuntimeService runtime,
            ToolApprovalService approvals,
            NodeExecutionPolicy executionPolicy,
            java.time.Duration pausedRetention,
            long pausedRetentionMax) {
        CheckpointStore checkpointStore = new DbCheckpointStore(checkpointRepository);
        this.agentExecutor =
                new AgentExecutor(checkpointStore, executionPolicy, 300000L);
        this.stateStore = new AgentRuntimeStateStore(
                executionRepository, checkpointStore, pausedRetention, pausedRetentionMax);
        this.eventBridge = new AgentRuntimeEventBridge(runtime);
        this.lifecycle =
                new AgentExecutionLifecycle(
                        cacheManager,
                        agentLoader,
                        executionRepository,
                        agentExecutor,
                        checkpointStore,
                        eventPublisher,
                        stateStore,
                        eventBridge,
                        approvals);
    }

    /**
     * 同步执行 Agent 当前版本，阻塞至完成、失败或暂停。
     *
     * @param actor 发起执行的租户与用户上下文
     * @param agentId 待执行 Agent 标识
     * @param input 图输入参数，生命周期服务会注入 actor 等上下文
     * @return 执行终态或暂停态快照（含输出）
     */
    @Override
    public Execution execute(ActorContext actor, String agentId, Map<String, Object> input) {
        return execute(actor, agentId, null, input);
    }

    /**
     * 同步执行 Agent 指定版本，阻塞至完成、失败或暂停；执行状态与检查点落库。
     *
     * @param actor 发起执行的租户与用户上下文
     * @param agentId 待执行 Agent 标识
     * @param version 目标版本，为空时解析为 Agent 当前版本
     * @param input 图输入参数，生命周期服务会注入 actor 等上下文
     * @return 执行终态或暂停态快照（含输出）
     */
    @Override
    public Execution execute(
            ActorContext actor, String agentId, String version, Map<String, Object> input) {
        return lifecycle.execute(actor, agentId, version, input);
    }

    /**
     * 流式执行 Agent 当前版本，逐节点事件以 Map 形式推送。
     *
     * @param actor 发起执行的租户与用户上下文
     * @param agentId 待执行 Agent 标识
     * @param input 图输入参数，生命周期服务会注入 actor 等上下文
     * @return 节点事件流
     */
    @Override
    public Flux<Map<String, Object>> executeStream(
            ActorContext actor, String agentId, Map<String, Object> input) {
        return executeStream(actor, agentId, null, input);
    }

    /**
     * 流式执行 Agent 指定版本，逐节点事件以 Map 形式推送。
     *
     * @param actor 发起执行的租户与用户上下文
     * @param agentId 待执行 Agent 标识
     * @param version 目标版本，为空时解析为 Agent 当前版本
     * @param input 图输入参数，生命周期服务会注入 actor 等上下文
     * @return 节点事件流
     */
    @Override
    public Flux<Map<String, Object>> executeStream(
            ActorContext actor, String agentId, String version, Map<String, Object> input) {
        return lifecycle.executeStream(actor, agentId, version, input);
    }

    /**
     * 请求暂停执行：状态以库为准，CAS 落库 RUNNING→PAUSED 后立即返回，
     * 工作线程在下一节点边界真正停下；执行不存在或已终态时抛错。
     *
     * @param actor 发起暂停的租户与用户上下文（校验执行归属）
     * @param executionId 待暂停的执行标识
     */
    @Override
    public void pause(ActorContext actor, String executionId) {
        lifecycle.pause(actor, executionId);
    }

    /**
     * 恢复暂停的执行：工作线程未停下时清暂停信号原地继续，
     * 否则等其退出后从检查点续跑，避免双 worker 重跑节点。
     *
     * @param actor 发起恢复的租户与用户上下文（校验执行归属）
     * @param executionId 待恢复的执行标识
     * @return 恢复后的执行快照
     */
    @Override
    public Execution resume(ActorContext actor, String executionId) {
        return lifecycle.resume(actor, executionId);
    }

    /**
     * 委托运行生命周期服务校验操作者并取消指定执行。
     *
     * @param actor 发起取消的租户及用户上下文
     * @param executionId 待取消的执行标识
     * @return 生命周期服务返回的执行状态快照
     */
    @Override
    public Execution cancel(ActorContext actor, String executionId) {
        return lifecycle.cancel(actor, executionId);
    }

    /**
     * 查询执行状态：优先内存活跃实例并与库中状态对齐，无活跃实例时读持久化记录。
     *
     * @param actor 查询者的租户与用户上下文（校验执行归属）
     * @param executionId 执行标识
     * @return 当前状态；执行不存在时返回 null
     */
    @Override
    public ExecutionStatus getStatus(ActorContext actor, String executionId) {
        return lifecycle.getStatus(actor, executionId);
    }

    /**
     * 查询执行详情：优先内存活跃实例并与库中状态对齐，无活跃实例时由持久化记录重建。
     *
     * @param actor 查询者的租户与用户上下文（校验执行归属）
     * @param executionId 执行标识
     * @return 执行快照；执行不存在时返回 null
     */
    @Override
    public Execution getExecution(ActorContext actor, String executionId) {
        return lifecycle.getExecution(actor, executionId);
    }

    /**
     * 按 Agent 查询执行历史：平台管理员可见本租户全部记录，普通用户仅见自己的。
     *
     * @param actor 查询者的租户与用户上下文
     * @param agentId Agent 标识
     * @param limit 最大返回条数，钳制到 1..100
     * @return 执行历史列表
     */
    @Override
    public List<Execution> getHistory(ActorContext actor, String agentId, int limit) {
        return lifecycle.getHistory(actor, agentId, limit);
    }

    /**
     * 按用户查询执行历史：非平台管理员只能查自己，查他人或 userId 为空时抛错。
     *
     * @param actor 查询者的租户与用户上下文
     * @param userId 被查询的用户标识
     * @param limit 最大返回条数，钳制到 1..100
     * @return 该用户的执行历史列表
     */
    @Override
    public List<Execution> getUserHistory(ActorContext actor, Long userId, int limit) {
        return lifecycle.getUserHistory(actor, userId, limit);
    }

    private static Map<String, Object> withActor(ActorContext actor, Map<String, Object> input) {
        return AgentExecutionLifecycle.withActor(actor, input);
    }

    private static Map<String, Object> withVersion(Map<String, Object> input, String version) {
        return AgentExecutionLifecycle.withVersion(input, version);
    }

    private static Map<String, Object> withRuntime(Map<String, Object> input, AiRun run) {
        return AgentExecutionLifecycle.withRuntime(input, run);
    }

    private long number(Object value) {
        return AgentRuntimeStateStore.number(value);
    }

    private String string(Object value) {
        return AgentRuntimeEventBridge.string(value);
    }

    private static ExecutionStatus resolveStatus(AgentExecutionBO bo) {
        return AgentRuntimeStateStore.resolveStatus(bo);
    }

    private static Map<String, Object> parseData(String data) {
        return AgentRuntimeStateStore.parseData(data);
    }

    private Execution createExecution(
            ActorContext actor, String agentId, String version, Map<String, Object> input) {
        return lifecycle.createExecution(actor, agentId, version, input);
    }

    private AgentDefinition getAgentDefinition(ActorContext actor, String agentId) {
        return lifecycle.getAgentDefinition(actor, agentId);
    }

    private AiRun startRuntime(Execution execution, Map<String, Object> input) {
        return eventBridge.start(execution, input);
    }

    private void appendRuntime(AiRun run, AiRunEventType type, String payload) {
        eventBridge.append(run, type, payload);
    }

    private void finishRuntime(AiRun run, Execution execution) {
        eventBridge.finish(run, execution);
    }

    static String publicFailureCode() {
        return "AGENT_EXECUTION_FAILED";
    }

    public static Integer toStoredStatus(ExecutionStatus status) {
        return AgentRuntimeStateStore.toStoredStatus(status);
    }

    public static ExecutionStatus fromStoredStatus(Integer storedStatus) {
        return AgentRuntimeStateStore.fromStoredStatus(storedStatus);
    }
}
