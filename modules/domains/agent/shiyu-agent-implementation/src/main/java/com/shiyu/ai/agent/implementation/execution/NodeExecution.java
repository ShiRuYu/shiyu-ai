package com.shiyu.ai.agent.implementation.execution;

import java.time.LocalDateTime;

/**
 * 单个图节点在一次执行中的运行记录：状态、输入输出、耗时与重试次数。
 */
public class NodeExecution {

    /**
     * 图中节点标识。
     */
    private final String nodeId;
    /**
     * 节点类型标识，来自图配置。
     */
    private final String nodeType;
    /**
     * 节点当前状态，与执行共用同一状态枚举。
     */
    private ExecutionStatus status;
    /**
     * 节点开始时收到的输入，未记录时为 null。
     */
    private Object input;
    /**
     * 节点完成时的产出，未完成时为 null。
     */
    private Object output;
    /**
     * 节点失败原因，未失败时为 null。
     */
    private String errorMessage;
    /**
     * 最近一次开始（或重试）的时间，未开始时为 null。
     */
    private LocalDateTime startTime;
    /**
     * 完成或失败的时间，未结束时为 null。
     */
    private LocalDateTime endTime;
    /**
     * 最近一次运行的毫秒数，未结束时为 null。
     */
    private Long durationMs;
    /**
     * 已重试次数，首次运行为 0。
     */
    private int retryCount;

    /**
     * 新建待执行的节点记录，重试次数为 0。
     *
     * @param nodeId 图中节点标识
     * @param nodeType 节点类型标识
     */
    public NodeExecution(String nodeId, String nodeType) {
        this.nodeId = nodeId;
        this.nodeType = nodeType;
        this.status = ExecutionStatus.PENDING;
        this.retryCount = 0;
    }

    /**
     * 置为运行中并记录开始时间；重试时覆盖上次开始时间。
     */
    public void start() {
        this.status = ExecutionStatus.RUNNING;
        this.startTime = LocalDateTime.now();
    }

    /**
     * 置为已完成，保存节点产出并结算本次耗时。
     *
     * @param output 节点产出，无产出时可为 null
     */
    public void complete(Object output) {
        this.status = ExecutionStatus.COMPLETED;
        this.output = output;
        this.endTime = LocalDateTime.now();
        if (startTime != null) {
            this.durationMs = java.time.Duration.between(startTime, endTime).toMillis();
        }
    }

    /**
     * 置为失败，保存失败原因并结算本次耗时。
     *
     * @param errorMessage 失败原因，供执行详情展示
     */
    public void fail(String errorMessage) {
        this.status = ExecutionStatus.FAILED;
        this.errorMessage = errorMessage;
        this.endTime = LocalDateTime.now();
        if (startTime != null) {
            this.durationMs = java.time.Duration.between(startTime, endTime).toMillis();
        }
    }

    /**
     * 重试次数加一，节点重试前调用。
     */
    public void incrementRetry() {
        this.retryCount++;
    }

    // Getters
    /**
     * 读取节点标识。
     *
     * @return 图中节点标识
     */
    public String getNodeId() {
        return nodeId;
    }

    /**
     * 读取节点类型。
     *
     * @return 节点类型标识
     */
    public String getNodeType() {
        return nodeType;
    }

    /**
     * 读取节点当前状态。
     *
     * @return 当前状态
     */
    public ExecutionStatus getStatus() {
        return status;
    }

    /**
     * 读取节点输入。
     *
     * @return 开始时记录的输入；未记录时为 null
     */
    public Object getInput() {
        return input;
    }

    /**
     * 读取节点产出。
     *
     * @return 完成时的输出；未完成时为 null
     */
    public Object getOutput() {
        return output;
    }

    /**
     * 读取失败原因。
     *
     * @return 错误信息；未失败时为 null
     */
    public String getErrorMessage() {
        return errorMessage;
    }

    /**
     * 读取最近一次开始时间。
     *
     * @return 开始时间；未开始时为 null
     */
    public LocalDateTime getStartTime() {
        return startTime;
    }

    /**
     * 读取结束时间。
     *
     * @return 完成或失败时间；未结束时为 null
     */
    public LocalDateTime getEndTime() {
        return endTime;
    }

    /**
     * 读取最近一次运行耗时。
     *
     * @return 毫秒数；未结束时为 null
     */
    public Long getDurationMs() {
        return durationMs;
    }

    /**
     * 读取已重试次数。
     *
     * @return 重试次数，首次运行为 0
     */
    public int getRetryCount() {
        return retryCount;
    }

    /**
     * 记录节点开始时收到的输入。
     *
     * @param input 节点输入
     */
    public void setInput(Object input) {
        this.input = input;
    }
}
