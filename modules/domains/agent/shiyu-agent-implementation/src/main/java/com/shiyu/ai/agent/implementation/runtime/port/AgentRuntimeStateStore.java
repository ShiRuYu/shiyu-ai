package com.shiyu.ai.agent.implementation.runtime.port;

import com.shiyu.ai.agent.implementation.checkpoint.CheckpointManager;
import com.shiyu.ai.agent.implementation.domain.enums.AgentExecutionStatus;
import com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO;
import com.shiyu.ai.agent.implementation.execution.Execution;
import com.shiyu.ai.agent.implementation.execution.ExecutionStatus;
import com.shiyu.ai.agent.implementation.port.repository.AgentExecutionRepository;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.error.DomainAccessDeniedException;

import lombok.extern.slf4j.Slf4j;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 管理 智能体 Runtime State 相关的运行时状态、注册信息或临时数据。
 */
@Slf4j
public final class AgentRuntimeStateStore {
    /**
     * 执行仓储，表示当前对象中的对应属性。
     */
    private final AgentExecutionRepository executionRepository;
    /**
     * checkpointManager 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final CheckpointManager checkpointManager;
    private final ConcurrentHashMap<String, Execution> activeExecutions = new ConcurrentHashMap<>();

    public AgentRuntimeStateStore(
            AgentExecutionRepository executionRepository, CheckpointManager checkpointManager) {
        this.executionRepository = executionRepository;
        this.checkpointManager = checkpointManager;
    }

    public Execution active(String executionId) {
        return activeExecutions.get(executionId);
    }

    public void put(Execution execution) {
        activeExecutions.put(execution.getExecutionId(), execution);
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

    public void cleanup(ActorContext actor, Execution execution) {
        if (execution.isSuperseded()) {
            activeExecutions.remove(execution.getExecutionId());
        } else if (execution.getStatus().isTerminal()) {
            activeExecutions.remove(execution.getExecutionId());
            checkpointManager.cleanCheckpoints(actor.tenantId(), execution.getExecutionId());
        } else if (execution.getStatus() == ExecutionStatus.PAUSED) {
            activeExecutions.remove(execution.getExecutionId());
        } else {
            activeExecutions.put(execution.getExecutionId(), execution);
        }
    }

    public static Integer toStoredStatus(ExecutionStatus status) {
        if (status == null) return null;
        return switch (status) {
            case PENDING, RUNNING -> AgentExecutionStatus.RUNNING.getCode();
            case PAUSED -> AgentExecutionStatus.PAUSED.getCode();
            case COMPLETED -> AgentExecutionStatus.SUCCESS.getCode();
            case FAILED -> AgentExecutionStatus.FAILED.getCode();
            case CANCELLED -> AgentExecutionStatus.CANCELLED.getCode();
        };
    }

    public static ExecutionStatus fromStoredStatus(Integer storedStatus) {
        AgentExecutionStatus status = AgentExecutionStatus.fromCode(storedStatus);
        if (status == null) return null;
        return switch (status) {
            case RUNNING -> ExecutionStatus.RUNNING;
            case SUCCESS -> ExecutionStatus.COMPLETED;
            case FAILED -> ExecutionStatus.FAILED;
            case PAUSED -> ExecutionStatus.PAUSED;
            case CANCELLED -> ExecutionStatus.CANCELLED;
        };
    }

    public static ExecutionStatus resolveStatus(AgentExecutionBO bo) {
        ExecutionStatus status = fromStoredStatus(bo.getStatus());
        if (status == ExecutionStatus.RUNNING && bo.getEndTime() != null) {
            return bo.getErrorMessage() == null || bo.getErrorMessage().isBlank()
                    ? ExecutionStatus.COMPLETED
                    : ExecutionStatus.FAILED;
        }
        return status;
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
            }
        }
        return 0;
    }
}
