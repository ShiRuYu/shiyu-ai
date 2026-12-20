package com.shiyu.ai.agent.implementation.lifecycle;

import com.shiyu.ai.agent.implementation.execution.ExecutionStatus;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * Agent 执行状态的合法迁移表，仅做校验、不持有状态：{@code PENDING} 可到 {@code RUNNING} 或 {@code CANCELLED}；
 * {@code RUNNING} 可到 {@code COMPLETED}、{@code FAILED}、{@code PAUSED} 或 {@code CANCELLED}；
 * {@code PAUSED} 可恢复 {@code RUNNING} 或 {@code CANCELLED}；{@code COMPLETED}、{@code FAILED}、{@code CANCELLED} 为终态，不可再迁移。
 */
public class AgentStateMachine {

    private static final Map<ExecutionStatus, Set<ExecutionStatus>> TRANSITIONS =
            new EnumMap<>(ExecutionStatus.class);

    static {
        TRANSITIONS.put(
                ExecutionStatus.PENDING,
                Set.of(ExecutionStatus.RUNNING, ExecutionStatus.CANCELLED));
        TRANSITIONS.put(
                ExecutionStatus.RUNNING,
                Set.of(
                        ExecutionStatus.COMPLETED,
                        ExecutionStatus.FAILED,
                        ExecutionStatus.PAUSED,
                        ExecutionStatus.CANCELLED));
        TRANSITIONS.put(
                ExecutionStatus.PAUSED, Set.of(ExecutionStatus.RUNNING, ExecutionStatus.CANCELLED));
        TRANSITIONS.put(ExecutionStatus.COMPLETED, Set.of());
        TRANSITIONS.put(ExecutionStatus.FAILED, Set.of());
        TRANSITIONS.put(ExecutionStatus.CANCELLED, Set.of());
    }

    /**
     * 尝试状态转换
     *
     * @param current 当前状态
     * @param target 目标状态
     * @throws IllegalStateException 如果转换非法
     */
    public static void transition(ExecutionStatus current, ExecutionStatus target) {
        Set<ExecutionStatus> allowed = TRANSITIONS.get(current);
        if (allowed == null || !allowed.contains(target)) {
            throw new IllegalStateException(String.format("非法状态转换: %s → %s", current, target));
        }
    }

    /** 检查状态转换是否合法 */
    public static boolean canTransition(ExecutionStatus current, ExecutionStatus target) {
        Set<ExecutionStatus> allowed = TRANSITIONS.get(current);
        return allowed != null && allowed.contains(target);
    }
}
