package com.shiyu.ai.agent.implementation.checkpoint;

import com.shiyu.ai.agent.contract.node.NodeActorContext;
import com.shiyu.ai.kernel.context.TenantId;

import lombok.extern.slf4j.Slf4j;

import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.checkpoint.BaseCheckpointSaver;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.Map;
import java.util.function.Consumer;
import com.shiyu.ai.agent.contract.node.NodeFields;

/**
 * 将 LangGraph4j 的节点检查点持久化到租户范围内的 Agent 检查点仓储。
 * RunnableConfig 的 threadId 必须是已经授权的执行标识。
 */
@Slf4j
public final class AgentGraphCheckpointSaver implements BaseCheckpointSaver {
    public static final String APPROVAL_ID_KEY = NodeFields.FieldKey.APPROVAL_ID.key();
    private static final String STARTED_NODE = "__agent_node_started__";
    private static final String INITIAL_NODE = "__agent_initial__";
    private static final String NONRESUMABLE_NODE = "__agent_nonresumable__";
    private static final String APPROVAL_PENDING_NODE = "__agent_approval_pending__";
    private final TenantId tenantId;
    private final String executionId;
    private final CheckpointStore checkpointStore;
    private final Consumer<String> checkpointRecorded;
    /** 最近一次成功写入的图检查点原件：框架 1.9 以 tag 末条还原最终状态，
     * 不可恢复标记落库的是空状态，必须用原件保住本次运行的实时结果。 */
    private volatile org.bsc.langgraph4j.checkpoint.Checkpoint lastGraphCheckpoint;

    /**
     * 创建只服务于一次已授权执行的检查点适配器。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     * @param checkpointStore 检查点仓储
     */
    public AgentGraphCheckpointSaver(TenantId tenantId, String executionId,
            CheckpointStore checkpointStore) {
        this(tenantId, executionId, checkpointStore, ignored -> {});
    }

    /** 检查点数据持久化后，才将其标识记录到所属执行中。 */
    public AgentGraphCheckpointSaver(TenantId tenantId, String executionId,
            CheckpointStore checkpointStore, Consumer<String> checkpointRecorded) {
        if (tenantId == null || executionId == null || executionId.isBlank() || checkpointStore == null) {
            throw new IllegalArgumentException("图检查点需要租户、执行标识和仓储");
        }
        if (checkpointRecorded == null) {
            throw new IllegalArgumentException("图检查点需要执行记录回调");
        }
        this.tenantId = tenantId;
        this.executionId = executionId;
        this.checkpointStore = checkpointStore;
        this.checkpointRecorded = checkpointRecorded;
    }

    /**
     * 列出当前执行可安全恢复的图检查点，隐藏未完成节点标记。
     *
     * @param config 包含已授权执行标识的运行配置
     * @return 本次执行可安全恢复的图检查点
     */
    @Override
    public Collection<org.bsc.langgraph4j.checkpoint.Checkpoint> list(RunnableConfig config) {
        requireExecution(config);
        return checkpointStore.listByExecutionId(tenantId, executionId).stream()
                .filter(checkpoint -> checkpoint.getNextNodeId() != null
                        && !requiresManualRecovery(checkpoint))
                .map(AgentGraphCheckpointSaver::toGraphCheckpoint)
                .toList();
    }

    /**
     * 读取最新图检查点，并拒绝旧检查点回放及未确认的节点执行。
     *
     * @param config 包含已授权执行标识及可选检查点标识的运行配置
     * @return 存在时返回最新可恢复图检查点
     */
    @Override
    public Optional<org.bsc.langgraph4j.checkpoint.Checkpoint> get(RunnableConfig config) {
        requireExecution(config);
        Checkpoint checkpoint = checkpointStore.loadByExecutionId(tenantId, executionId);
        if (checkpoint == null || !executionId.equals(checkpoint.getExecutionId())
                || !tenantId.equals(checkpoint.getTenantId())
                || checkpoint.getNextNodeId() == null) {
            return Optional.empty();
        }
        if (isStartedMarker(checkpoint)) {
            throw new IllegalStateException("节点可能已执行但结果检查点未保存，拒绝重复副作用");
        }
        if (isNonresumableMarker(checkpoint)) {
            throw new IllegalStateException("图状态含无法无损恢复的值，拒绝自动续跑");
        }
        if (config.checkPointId().isPresent()
                && !config.checkPointId().get().equals(checkpoint.getCheckpointId())) {
            throw new IllegalStateException("指定检查点不是最新检查点，拒绝回放旧节点");
        }
        return Optional.of(toGraphCheckpoint(checkpoint));
    }

    /**
     * 执行启动时保存初始检查点，覆盖首个节点执行前就被暂停的缺口：
     * 恢复时从起始节点以保存的输入续跑。输入不可无损恢复时按
     * nonresumable 规则改写为禁止自动续跑标记。
     *
     * @param config 当前图运行配置
     * @param startNode 起始节点 ID
     * @param state 图输入状态
     */
    public void markInitial(RunnableConfig config, String startNode,
            Map<String, Object> state) {
        requireExecution(config);
        if (startNode == null || startNode.isBlank()) {
            throw new IllegalArgumentException("起始节点标识不能为空");
        }
        Map<String, Object> publicState = NodeActorContext.publicData(state);
        boolean resumable;
        try {
            CheckpointStateCodec.typeHints(publicState);
            resumable = true;
        } catch (IllegalArgumentException unsupportedState) {
            // 状态含不可无损恢复的类型：改写为 nonresumable 标记，warn 带原因便于事后解释为何不能自动续跑。
            resumable = false;
            log.warn(
                    "检查点状态不可无损恢复，标记为不可自动续跑: executionId={}, reason={}",
                    executionId,
                    unsupportedState.getMessage());
        }
        saveAndRecord(new Checkpoint(tenantId, executionId,
                UUID.randomUUID().toString().replace("-", ""),
                resumable ? INITIAL_NODE : NONRESUMABLE_NODE,
                startNode, resumable ? publicState : Map.of()));
    }

    /**
     * 在调用节点前持久化执行意图；若节点执行后未写成结果检查点，恢复必须拒绝重放。
     *
     * @param config 当前图运行配置
     * @param nodeId 即将执行的节点
     * @param state 节点执行前的图状态
     */
    public void markNodeStarted(RunnableConfig config, String nodeId,
            Map<String, Object> state) {
        requireExecution(config);
        if (nodeId == null || nodeId.isBlank()) {
            throw new IllegalArgumentException("节点标识不能为空");
        }
        saveAndRecord(new Checkpoint(tenantId, executionId,
                UUID.randomUUID().toString().replace("-", ""),
                STARTED_NODE, nodeId, Map.of()));
    }

    /** 保存待审批工具执行前的状态，不执行该工具。 */
    public void markApprovalPending(RunnableConfig config, String nodeId,
            Map<String, Object> state, String approvalId) {
        requireExecution(config);
        if (nodeId == null || nodeId.isBlank()
                || approvalId == null || approvalId.isBlank()) {
            throw new IllegalArgumentException("approval checkpoint requires node and approval ID");
        }
        Map<String, Object> pendingState = new LinkedHashMap<>(NodeActorContext.publicData(state));
        pendingState.put(APPROVAL_ID_KEY, approvalId);
        CheckpointStateCodec.typeHints(pendingState);
        saveAndRecord(new Checkpoint(tenantId, executionId,
                UUID.randomUUID().toString().replace("-", ""),
                APPROVAL_PENDING_NODE, nodeId, pendingState));
    }

    /**
     * 保存节点结果；不能无损恢复的状态改写为禁止自动续跑标记。
     *
     * @param config 当前图运行配置
     * @param checkpoint LangGraph4j 生成的节点结果检查点
     * @return 带持久化检查点标识的运行配置
     */
    @Override
    public RunnableConfig put(RunnableConfig config,
            org.bsc.langgraph4j.checkpoint.Checkpoint checkpoint) {
        requireExecution(config);
        if (checkpoint == null || checkpoint.getId() == null
                || checkpoint.getNextNodeId() == null) {
            throw new IllegalArgumentException("图检查点缺少标识或下一节点");
        }
        Map<String, Object> publicState = NodeActorContext.publicData(checkpoint.getState());
        boolean resumable;
        try {
            CheckpointStateCodec.typeHints(publicState);
            resumable = true;
        } catch (IllegalArgumentException unsupportedState) {
            // 状态含不可无损恢复的类型：改写为 nonresumable 标记，warn 带原因便于事后解释为何不能自动续跑。
            resumable = false;
            log.warn(
                    "检查点状态不可无损恢复，标记为不可自动续跑: executionId={}, reason={}",
                    executionId,
                    unsupportedState.getMessage());
        }
        saveAndRecord(new Checkpoint(tenantId, executionId, checkpoint.getId(),
                resumable ? checkpoint.getNodeId() : NONRESUMABLE_NODE,
                checkpoint.getNextNodeId(), resumable ? publicState : Map.of()));
        lastGraphCheckpoint = checkpoint;
        return config.withCheckPointId(checkpoint.getId());
    }

    private void saveAndRecord(Checkpoint checkpoint) {
        checkpointStore.save(tenantId, checkpoint);
        checkpointRecorded.accept(checkpoint.getCheckpointId());
    }

    /**
     * 生成已持久化检查点的释放标记，实际清理由执行生命周期控制。
     *
     * @param config 当前图运行配置
     * @return 本次执行检查点的释放标记
     */
    @Override
    public Tag release(RunnableConfig config) {
        requireExecution(config);
        return new Tag(executionId, rawCheckpoints());
    }

    /**
     * 按指定线程标识释放检查点；本适配器只服务单个执行，标识必须与执行一致。
     *
     * @param config 当前图运行配置
     * @param threadId 框架传入的线程标识
     * @return 本次执行检查点的释放标记
     */
    @Override
    public Tag release(RunnableConfig config, String threadId) {
        if (!executionId.equals(threadId)) {
            throw new IllegalStateException("图检查点执行标识不匹配");
        }
        return release(config);
    }

    /**
     * 异常结束时生成释放标记；检查点保留在仓储中供恢复，实际清理由执行生命周期控制。
     *
     * @param config 当前图运行配置
     * @param error 图运行异常
     * @return 本次执行检查点的释放标记
     */
    @Override
    public Tag releaseOnError(RunnableConfig config, Throwable error) {
        log.warn(
                "图运行异常，保留检查点供恢复: executionId={}, errorType={}",
                executionId,
                error == null ? null : error.getClass().getSimpleName());
        // 重新抛出原异常：返回空 tag 会让框架以“tag 无检查点”掩盖根因。
        if (error instanceof RuntimeException runtime) {
            throw runtime;
        }
        throw new IllegalStateException("图运行异常", error);
    }

    /**
     * 登记框架中断元数据；项目审批/暂停走自有检查点标记，这里直接确认登记完成。
     *
     * @param config 当前图运行配置
     * @param metadata 中断元数据
     * @return 已完成的登记结果
     */
    @Override
    public <State extends org.bsc.langgraph4j.state.AgentState>
            java.util.concurrent.CompletableFuture<
                    org.bsc.langgraph4j.action.InterruptionMetadata<State>>
            registerInterruption(
                    RunnableConfig config,
                    org.bsc.langgraph4j.action.InterruptionMetadata<State> metadata) {
        requireExecution(config);
        return java.util.concurrent.CompletableFuture.completedFuture(metadata);
    }

    /**
     * 查询指定版本的检查点标记；仓储不做版本分档，返回当前全部可恢复检查点。
     *
     * @param config 当前图运行配置
     * @param version 框架传入的版本号
     * @return 当前检查点标记
     */
    @Override
    public Optional<Tag> tag(RunnableConfig config, Integer version) {
        return Optional.of(new Tag(executionId, version, rawCheckpoints()));
    }

    /** 子图检查点适配器登记表（内存）：项目子 Agent 走独立执行，此处仅满足框架接口。 */
    private final Map<String, BaseCheckpointSaver> subGraphSavers =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 登记子图检查点适配器，供框架在恢复时枚举。
     *
     * @param parentConfig 父图运行配置
     * @param subGraphConfig 子图运行配置
     * @param saver 子图检查点适配器
     */
    @Override
    public void putSubGraphSaver(
            RunnableConfig parentConfig, RunnableConfig subGraphConfig, BaseCheckpointSaver saver) {
        requireExecution(parentConfig);
        String subThreadId =
                subGraphConfig == null ? null : subGraphConfig.threadId().orElse(null);
        if (subThreadId == null || saver == null) {
            throw new IllegalArgumentException("子图检查点需要线程标识和适配器");
        }
        subGraphSavers.put(subThreadId, saver);
    }

    /**
     * 列出已登记的子图检查点适配器。
     *
     * @param config 父图运行配置
     * @return 子图适配器清单
     */
    @Override
    public Collection<SubGraphSaver> listSubGraphSaver(RunnableConfig config) {
        requireExecution(config);
        return subGraphSavers.entrySet().stream()
                .map(entry -> new SubGraphSaver(entry.getKey(), entry.getValue()))
                .toList();
    }

    /**
     * 框架 1.9 起以 tag 末条检查点还原最终状态，终局检查点下一节点为空，
     * 不能沿用 list 的可恢复过滤；这里返回仓储原始顺序的全部检查点。
     */
    private List<org.bsc.langgraph4j.checkpoint.Checkpoint> rawCheckpoints() {
        List<Checkpoint> stored = checkpointStore.listByExecutionId(tenantId, executionId);
        List<org.bsc.langgraph4j.checkpoint.Checkpoint> raw;
        if (stored == null || stored.isEmpty()) {
            Checkpoint latest = checkpointStore.loadByExecutionId(tenantId, executionId);
            raw = latest == null ? List.of() : List.of(toGraphCheckpoint(latest));
        } else {
            raw = stored.stream().map(AgentGraphCheckpointSaver::toGraphCheckpoint).toList();
        }
        org.bsc.langgraph4j.checkpoint.Checkpoint last = lastGraphCheckpoint;
        if (last == null) {
            return raw;
        }
        List<org.bsc.langgraph4j.checkpoint.Checkpoint> merged =
                new java.util.ArrayList<>(raw.stream()
                        .filter(cp -> !last.getId().equals(cp.getId()))
                        .toList());
        merged.add(last);
        return List.copyOf(merged);
    }

    private void requireExecution(RunnableConfig config) {
        if (config == null || !executionId.equals(config.threadId().orElse(null))) {
            throw new IllegalStateException("图检查点执行标识不匹配");
        }
    }

    /**
     * 判断最新检查点是否表示节点已开始但结果尚未持久化。
     *
     * @param checkpoint 待检查的检查点
     * @return 需要人工处理、禁止自动重放时返回 true
     */
    public static boolean isStartedMarker(Checkpoint checkpoint) {
        if (checkpoint == null) return false;
        return STARTED_NODE.equals(checkpoint.getNodeId());
    }

    /** 判断节点是否停在获批操作执行前，安全等待审批。 */
    public static boolean isApprovalPending(Checkpoint checkpoint) {
        return checkpoint != null && APPROVAL_PENDING_NODE.equals(checkpoint.getNodeId());
    }

    /** 判断检查点是否为执行启动时保存的初始检查点，可从起始节点恢复。 */
    public static boolean isInitialMarker(Checkpoint checkpoint) {
        return checkpoint != null && INITIAL_NODE.equals(checkpoint.getNodeId());
    }

    /**
     * 判断检查点是否缺少安全自动恢复所需的节点结果或状态类型。
     *
     * @param checkpoint 待检查的检查点
     * @return 需要人工处理时返回 true
     */
    public static boolean requiresManualRecovery(Checkpoint checkpoint) {
        return isStartedMarker(checkpoint) || isNonresumableMarker(checkpoint);
    }

    private static boolean isNonresumableMarker(Checkpoint checkpoint) {
        return checkpoint != null && NONRESUMABLE_NODE.equals(checkpoint.getNodeId());
    }

    private static org.bsc.langgraph4j.checkpoint.Checkpoint toGraphCheckpoint(
            Checkpoint checkpoint) {
        return org.bsc.langgraph4j.checkpoint.Checkpoint.builder()
                .id(checkpoint.getCheckpointId())
                .nodeId(checkpoint.getNodeId())
                .nextNodeId(checkpoint.getNextNodeId())
                .state(checkpoint.getState())
                .build();
    }
}
