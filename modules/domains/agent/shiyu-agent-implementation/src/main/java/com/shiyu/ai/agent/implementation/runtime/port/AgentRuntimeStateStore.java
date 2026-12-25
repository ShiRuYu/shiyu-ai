package com.shiyu.ai.agent.implementation.runtime.port;

import com.shiyu.ai.agent.implementation.checkpoint.CheckpointStore;
import com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.execution.AgentExecutionStatusMapper;
import com.shiyu.ai.agent.implementation.execution.ExecutionStatus;
import com.shiyu.ai.agent.implementation.port.repository.AgentExecutionRepository;
import com.shiyu.ai.common.foundation.cache.CacheFactory;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.error.DomainAccessDeniedException;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Ticker;

import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 执行状态的内存注册表与持久化协调入口。
 *
 * <p>运行中的执行登记在无过期注册表（长节点不能被 TTL 误过期）；暂停停下后
 * Execution 实例进带 TTL 与容量上限的保留区，短时间恢复可直接复用内存实例，
 * 过期或淘汰只丢内存副本，库里状态与检查点不动，恢复自动走查库重建。
 * 库始终是权威：内存实例使用前经 {@link #effective} 与库 reconcile。
 */
@Slf4j
public final class AgentRuntimeStateStore {
    /** 执行状态仓储，库是状态权威，内存实例使用前与之 reconcile。 */
    private final AgentExecutionRepository executionRepository;
    /** 检查点存储，执行终态清理时删除对应检查点。 */
    private final CheckpointStore checkpointStore;
    /** 运行中执行的注册表，无过期；工作线程存活期间的取消/暂停定位靠它。 */
    private final ConcurrentHashMap<String, Execution> activeExecutions = new ConcurrentHashMap<>();
    /** 暂停执行的内存保留区：TTL 过期或容量淘汰只丢副本，不动库里状态。 */
    private final Cache<String, Execution> pausedRetention;
    /** 保留时长或上限非正时关闭保留，暂停后立即移除（一期行为）。 */
    private final boolean retentionEnabled;

    /** 暂停保留默认时长。 */
    public static final Duration DEFAULT_PAUSED_RETENTION = Duration.ofMinutes(30);
    /** 暂停保留默认容量上限。 */
    public static final long DEFAULT_PAUSED_RETENTION_MAX = 1000L;

    /**
     * 以默认保留策略（30 分钟、最多 1000 个）创建状态存储。
     *
     * @param executionRepository 执行状态仓储，库是状态权威
     * @param checkpointStore 检查点存储，终态清理时删除检查点
     */
    public AgentRuntimeStateStore(
            AgentExecutionRepository executionRepository, CheckpointStore checkpointStore) {
        this(executionRepository, checkpointStore,
                DEFAULT_PAUSED_RETENTION, DEFAULT_PAUSED_RETENTION_MAX);
    }

    /**
     * 以指定保留策略创建状态存储。
     *
     * @param executionRepository 执行状态仓储，库是状态权威
     * @param checkpointStore 检查点存储，终态清理时删除检查点
     * @param pausedRetention 暂停实例内存保留时长；为空取默认，非正关闭保留
     * @param pausedRetentionMax 保留区容量上限；非正关闭保留
     */
    public AgentRuntimeStateStore(
            AgentExecutionRepository executionRepository,
            CheckpointStore checkpointStore,
            Duration pausedRetention,
            long pausedRetentionMax) {
        this(executionRepository, checkpointStore, pausedRetention, pausedRetentionMax,
                Ticker.systemTicker());
    }

    /** 测试可注入假时钟验证 TTL 过期，不必真等保留时长。 */
    AgentRuntimeStateStore(
            AgentExecutionRepository executionRepository,
            CheckpointStore checkpointStore,
            Duration pausedRetention,
            long pausedRetentionMax,
            Ticker ticker) {
        this.executionRepository = executionRepository;
        this.checkpointStore = checkpointStore;
        Duration retention = pausedRetention == null
                ? DEFAULT_PAUSED_RETENTION : pausedRetention;
        this.retentionEnabled = !retention.isNegative() && !retention.isZero()
                && pausedRetentionMax > 0;
        this.pausedRetention =
                CacheFactory.newCache(
                        "agent.paused-retention",
                        builder ->
                                builder.expireAfterWrite(
                                                retentionEnabled
                                                        ? retention
                                                        : Duration.ofMillis(1))
                                        .maximumSize(Math.max(1L, pausedRetentionMax))
                                        .ticker(ticker)
                                        .evictionListener(
                                                (String id,
                                                        Execution evicted,
                                                        com.github.benmanes.caffeine.cache
                                                                        .RemovalCause
                                                                cause) ->
                                                        log.debug(
                                                                "暂停执行内存副本已淘汰:"
                                                                        + " executionId={},"
                                                                        + " cause={}",
                                                                id,
                                                                cause)));
    }

    /**
     * 定位本地执行实例：先查运行注册表，再查暂停保留区。
     * 命中保留区不代表状态可信，调用方须经 {@link #effective} 与库 reconcile。
     *
     * @param executionId 执行标识
     * @return 本地实例；不在内存（从未在本实例运行、已过期或已淘汰）时为空
     */
    public Execution active(String executionId) {
        Execution running = activeExecutions.get(executionId);
        return running != null ? running : pausedRetention.getIfPresent(executionId);
    }

    /**
     * 登记为运行中执行并移出暂停保留区，运行期间不受 TTL 影响。
     *
     * @param execution 开始或恢复运行的执行实例
     */
    public void put(Execution execution) {
        activeExecutions.put(execution.getExecutionId(), execution);
        pausedRetention.invalidate(execution.getExecutionId());
    }

    /**
     * 仅当注册表里仍是同一实例时移除，避免误删后来登记的新实例。
     *
     * @param execution 已确认终态或被接管、应离开内存注册表的实例
     */
    public void evict(Execution execution) {
        activeExecutions.remove(execution.getExecutionId(), execution);
        pausedRetention.asMap().remove(execution.getExecutionId(), execution);
    }

    /** 触发保留区过期与容量淘汰的同步清理，供测试断言。 */
    void cleanUpRetention() {
        pausedRetention.cleanUp();
    }

    /** 当前保留区中的暂停实例数，供测试断言容量淘汰。 */
    long retainedCount() {
        pausedRetention.cleanUp();
        return pausedRetention.estimatedSize();
    }

    public Execution effective(ActorContext actor, Execution execution) {
        AgentExecutionBO persisted =
                executionRepository.selectByExecutionId(
                        actor.tenantId(), execution.getExecutionId());
        if (persisted == null) return execution;
        Execution authoritative = rebuild(persisted);
        execution.reconcile(authoritative);
        return execution;
    }

    public Execution save(ActorContext actor, Execution execution) {
        if (execution.isSuperseded()) return execution;
        AgentExecutionBO existing =
                executionRepository.selectByExecutionId(
                        actor.tenantId(), execution.getExecutionId());
        if (existing == null) {
            AgentExecutionBO inserted = toRecord(actor, execution, null);
            executionRepository.insert(actor.tenantId(), inserted);
            return execution;
        }

        ExecutionStatus persistedStatus = resolveStatus(existing);
        ExecutionStatus requestedStatus = execution.getStatus();
        if (persistedStatus == null || persistedStatus.isTerminal()) {
            execution.reconcile(rebuild(existing));
            return execution;
        }
        if (!canTransition(persistedStatus, requestedStatus)) {
            execution.reconcile(rebuild(existing));
            return execution;
        }

        AgentExecutionBO update = toRecord(actor, execution, existing);
        if (executionRepository.updateIfStatus(
                        actor.tenantId(), update, existing.getStatus())
                == 1) {
            return execution;
        }

        AgentExecutionBO winner =
                executionRepository.selectByExecutionId(
                        actor.tenantId(), execution.getExecutionId());
        if (winner == null) throw new IllegalStateException("执行记录在状态更新期间消失");
        execution.reconcile(rebuild(winner));
        return execution;
    }

    /** 仅更新检查点指针，不写入可能过期的执行状态快照。 */
    public Execution recordCheckpoint(
            ActorContext actor, Execution execution, String checkpointId) {
        ExecutionStatus requestedStatus = execution.getStatus();
        if (requestedStatus != ExecutionStatus.RUNNING
                && requestedStatus != ExecutionStatus.PAUSED) {
            throw new IllegalStateException("只有活动执行可以记录检查点");
        }
        Integer expectedStatus = toStoredStatus(requestedStatus);
        if (executionRepository.updateCheckpointIfStatus(
                        actor.tenantId(), execution.getExecutionId(), checkpointId, expectedStatus)
                == 1) {
            execution.setLastCheckpointId(checkpointId);
            return execution;
        }
        AgentExecutionBO persisted =
                executionRepository.selectByExecutionId(
                        actor.tenantId(), execution.getExecutionId());
        if (persisted == null) throw new IllegalStateException("执行记录在检查点更新期间消失");
        if (requestedStatus == ExecutionStatus.RUNNING
                && resolveStatus(persisted) == ExecutionStatus.PAUSED) {
            if (executionRepository.updateCheckpointIfStatus(
                            actor.tenantId(), execution.getExecutionId(), checkpointId,
                            toStoredStatus(ExecutionStatus.PAUSED))
                    == 1) {
                persisted.setLastCheckpointId(checkpointId);
            } else {
                persisted = executionRepository.selectByExecutionId(
                        actor.tenantId(), execution.getExecutionId());
                if (persisted == null) {
                    throw new IllegalStateException("执行记录在检查点更新期间消失");
                }
            }
        }
        execution.reconcile(rebuild(persisted));
        return execution;
    }

    private static AgentExecutionBO toRecord(
            ActorContext actor, Execution execution, AgentExecutionBO existing) {
        AgentExecutionBO bo = new AgentExecutionBO();
        bo.setExecutionId(execution.getExecutionId());
        bo.setAgentId(execution.getAgentId());
        bo.setVersion(execution.getVersion());
        bo.setTenantId(actor.tenantId().value());
        bo.setSessionId(execution.getSessionId());
        bo.setLastCheckpointId(execution.getLastCheckpointId());
        bo.setInputData(JSONUtils.toJsonString(execution.getInput()));
        bo.setOutputData(JSONUtils.toJsonString(execution.getOutput()));
        bo.setStatus(toStoredStatus(execution.getStatus()));
        bo.setErrorMessage(execution.getErrorMessage());
        bo.setStartTime(execution.getStartTime());
        bo.setEndTime(execution.getEndTime());
        bo.setDurationMs(execution.getDurationMs());
        if (existing != null) {
            bo.setUserId(existing.getUserId());
            bo.setId(existing.getId());
        } else {
            bo.setUserId(actor.userId().value());
        }
        return bo;
    }

    private static boolean canTransition(
            ExecutionStatus persisted, ExecutionStatus requested) {
        if (persisted == requested) return true;
        return switch (requested) {
            case PAUSED, COMPLETED, FAILED -> persisted == ExecutionStatus.RUNNING;
            case CANCELLED -> persisted == ExecutionStatus.RUNNING
                    || persisted == ExecutionStatus.PAUSED;
            case PENDING, RUNNING -> false;
        };
    }

    /** 原子地将持久化的暂停执行认领为运行中。 */
    public boolean claimPausedForResume(ActorContext actor, Execution execution) {
        return executionRepository.claimPausedForResume(
                actor.tenantId(), execution.getExecutionId(), execution.getLastCheckpointId());
    }

    public Execution rebuild(AgentExecutionBO bo) {
        Map<String, Object> input = parseData(bo.getInputData());
        if (bo.getTenantId() != null) {
            input = input == null ? new HashMap<>() : new HashMap<>(input);
            input.put(
                    com.shiyu.ai.agent.contract.node.NodeFields.FieldKey.TENANT_ID.key(),
                    bo.getTenantId());
        }
        Execution execution = Execution.restore(
                bo.getExecutionId(),
                bo.getAgentId(),
                bo.getVersion(),
                resolveStatus(bo),
                input,
                parseData(bo.getOutputData()),
                bo.getErrorMessage(),
                bo.getUserId(),
                bo.getSessionId(),
                bo.getStartTime(),
                bo.getEndTime(),
                bo.getDurationMs());
        execution.setLastCheckpointId(bo.getLastCheckpointId());
        return execution;
    }

    public AgentExecutionBO persisted(ActorContext actor, String executionId) {
        return executionRepository.selectByExecutionId(actor.tenantId(), executionId);
    }

    public void ensureAccessible(ActorContext actor, Execution execution) {
        long executionTenant =
                number(execution.getInput() == null ? null : execution.getInput().get("tenantId"));
        if (executionTenant <= 0) {
            throw new IllegalStateException("执行实例不存在");
        }
        actor.requireTenant(new TenantId(executionTenant));
        if (!actor.platformAdmin()
                && (actor.userId() == null
                        || !Objects.equals(actor.userId().value(), execution.getUserId()))) {
            throw new DomainAccessDeniedException("AGENT_EXECUTION_ACCESS_DENIED", "执行实例不存在");
        }
    }

    /**
     * 执行离开工作线程后的内存归置：终态与被接管立即移除（终态同时删检查点），
     * 暂停进保留区等 TTL 过期或容量淘汰，运行中留在无过期注册表。
     * 保留区不持有线程——工作线程在暂停 unwind 后已释放。
     *
     * @param actor 当前操作者上下文，终态删检查点时确定租户
     * @param execution 已停下或刚完成一轮运行的执行实例
     */
    public void cleanup(ActorContext actor, Execution execution) {
        if (execution.isSuperseded()) {
            evict(execution);
        } else if (execution.getStatus().isTerminal()) {
            evict(execution);
            checkpointStore.deleteByExecutionId(actor.tenantId(), execution.getExecutionId());
        } else if (execution.getStatus() == ExecutionStatus.PAUSED) {
            activeExecutions.remove(execution.getExecutionId(), execution);
            if (retentionEnabled) {
                pausedRetention.put(execution.getExecutionId(), execution);
            } else {
                pausedRetention.invalidate(execution.getExecutionId());
            }
        } else {
            put(execution);
        }
    }

    public static Integer toStoredStatus(ExecutionStatus status) {
        return AgentExecutionStatusMapper.toStoredStatus(status);
    }

    public static ExecutionStatus fromStoredStatus(Integer storedStatus) {
        return AgentExecutionStatusMapper.fromStoredStatus(storedStatus);
    }

    public static ExecutionStatus resolveStatus(AgentExecutionBO bo) {
        return AgentExecutionStatusMapper.resolveStatus(bo);
    }

    public static Map<String, Object> parseData(String data) {
        return data == null ? null : JSONUtils.parseMap(data);
    }

    public static long number(Object value) {
        if (value instanceof Number n) return n.longValue();
        if (value != null) {
            try {
                return Long.parseLong(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                // 历史/外部数据非数字时按 0 处理，属预期容错。
            }
        }
        return 0;
    }
}
