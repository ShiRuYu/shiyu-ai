package com.shiyu.ai.agent.implementation.execution;

/**
 * 一次 Agent 执行（及单个节点执行）的生命周期状态。
 * 暂停只改状态、由工作线程在节点边界协作停止；只有取消才中断运行。
 */
public enum ExecutionStatus {
    /** 等待执行 */
    PENDING,
    /** 执行中 */
    RUNNING,
    /** 已暂停 */
    PAUSED,
    /** 已完成 */
    COMPLETED,
    /** 执行失败 */
    FAILED,
    /** 已取消 */
    CANCELLED;

    /**
     * 是否为终态（已完成、失败或已取消）；终态后不再接受启动、暂停或恢复。
     *
     * @return 终态时为 true
     */
    public boolean isTerminal() {
        return this == COMPLETED || this == FAILED || this == CANCELLED;
    }

    /**
     * 是否可暂停：仅运行中可暂停，暂停信号在下一节点边界生效。
     *
     * @return 运行中时为 true
     */
    public boolean canPause() {
        return this == RUNNING;
    }

    /**
     * 是否可恢复：仅已暂停可恢复，恢复从检查点重载状态续跑。
     *
     * @return 已暂停时为 true
     */
    public boolean canResume() {
        return this == PAUSED;
    }
}
