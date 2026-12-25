package com.shiyu.ai.agent.implementation.execution;

import com.shiyu.ai.common.foundation.utils.Ids;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 一次 Agent 图执行的内存状态：输入、输出、节点执行记录与暂停/接管标志。
 * 状态流转在此收口（暂停只置信号、节点边界协作停止，取消才定终态），
 * 持久化由调用方经仓储以状态条件更新完成。
 */
public class Execution {

    /**
     * 本次执行唯一标识；新建时生成无连字符 UUID。
     */
    private final String executionId;
    /**
     * 被执行的 Agent 标识。
     */
    private final String agentId;
    /**
     * 执行所用的 Agent 版本号。
     */
    private final String version;
    /**
     * 当前生命周期状态，工作线程与控制线程间可见。
     */
    private volatile ExecutionStatus status;
    /** 人工暂停信号已到达，工作线程应在下一节点边界停下。 */
    private volatile boolean pauseRequested;
    /** 工作线程已开始因暂停 unwind，恢复不能再走原地继续。 */
    private volatile boolean pauseUnwinding;
    private volatile boolean superseded;
    private volatile boolean yieldAfterCheckpoint;
    private volatile Runnable stateRefresh = () -> {};
    /**
     * 启动图执行的初始输入状态。
     */
    private final Map<String, Object> input;
    /**
     * 完成时保存的最终图状态，未完成时为 null。
     */
    private Map<String, Object> output;
    /**
     * 失败原因，未失败时为 null。
     */
    private String errorMessage;
    /**
     * 发起执行的用户标识，可为空。
     */
    private Long userId;
    /**
     * 所属会话标识，可为空。
     */
    private String sessionId;
    /**
     * 首次启动时间，恢复续跑不重置。
     */
    private LocalDateTime startTime;
    /**
     * 进入终态的时间，未结束时为 null。
     */
    private LocalDateTime endTime;
    /**
     * 从启动到终态的毫秒数；未结束或无启动时间时为 null。
     */
    private Long durationMs;
    /**
     * 各节点执行记录，按追加顺序排列。
     */
    private final List<NodeExecution> nodeExecutions;
    /**
     * 最近保存的检查点标识，恢复时据此定位续跑点，可为空。
     */
    private String lastCheckpointId;

    /**
     * 新建待执行（PENDING）的执行并生成随机标识。
     *
     * @param agentId 被执行的 Agent 标识
     * @param version Agent 版本号
     * @param input 图执行的初始输入状态
     */
    public Execution(String agentId, String version, Map<String, Object> input) {
        this(
                Ids.compact(),
                agentId,
                version,
                ExecutionStatus.PENDING,
                input);
    }

    private Execution(
            String executionId,
            String agentId,
            String version,
            ExecutionStatus status,
            Map<String, Object> input) {
        this.executionId = executionId;
        this.agentId = agentId;
        this.version = version;
        this.status = status;
        this.input = input;
        this.nodeExecutions = new ArrayList<>();
    }

    /**
     * 从持久化记录重建执行对象：不生成新标识、不改变状态，
     * 供多实例协调时与本地副本对账或恢复续跑前加载。
     *
     * @param executionId 执行标识
     * @param agentId 被执行的 Agent 标识
     * @param version Agent 版本号
     * @param status 持久化的状态，为 null 时按待执行处理
     * @param input 初始输入状态
     * @param output 已保存的最终图状态，未完成时为 null
     * @param errorMessage 已保存的失败原因，未失败时为 null
     * @param userId 发起执行的用户标识，可为 null
     * @param sessionId 所属会话标识，可为 null
     * @param startTime 首次启动时间，未启动时为 null
     * @param endTime 进入终态的时间，未结束时为 null
     * @param durationMs 已结算的耗时毫秒数，未结束时为 null
     * @return 重建的执行对象；节点执行记录为空，待调用方补齐
     */
    public static Execution restore(
            String executionId,
            String agentId,
            String version,
            ExecutionStatus status,
            Map<String, Object> input,
            Map<String, Object> output,
            String errorMessage,
            Long userId,
            String sessionId,
            LocalDateTime startTime,
            LocalDateTime endTime,
            Long durationMs) {
        Execution execution =
                new Execution(
                        executionId,
                        agentId,
                        version,
                        status == null ? ExecutionStatus.PENDING : status,
                        input);
        execution.output = output;
        execution.errorMessage = errorMessage;
        execution.userId = userId;
        execution.sessionId = sessionId;
        execution.startTime = startTime;
        execution.endTime = endTime;
        execution.durationMs = durationMs;
        return execution;
    }

    /**
     * 将非终态执行置为运行中；首次启动时记录开始时间，
     * 恢复续跑时保留原开始时间。终态调用抛 IllegalStateException。
     */
    public synchronized void start() {
        requireNonTerminal();
        this.status = ExecutionStatus.RUNNING;
        if (this.startTime == null) this.startTime = LocalDateTime.now();
    }

    /**
     * 将运行中的执行确定为完成态。其他终态已经先到达时保留原结果。
     *
     * @param output 成功执行生成的最终图状态
     * @return 本次调用成功确定完成终态时返回 true
     */
    public boolean complete(Map<String, Object> output) {
        if (isSuperseded()) stateRefresh.run();
        synchronized (this) {
            if (superseded || status != ExecutionStatus.RUNNING) return false;
        }
        synchronized (this) {
            if (superseded || status != ExecutionStatus.RUNNING) return false;
            this.status = ExecutionStatus.COMPLETED;
            this.output = output;
            this.endTime = LocalDateTime.now();
            this.durationMs = java.time.Duration.between(startTime, endTime).toMillis();
            return true;
        }
    }

    /**
     * 将执行确定为失败态。其他终态已经先到达时保留原结果。
     *
     * @param errorMessage 供执行详情展示的失败原因
     * @return 本次调用成功确定失败终态时返回 true
     */
    public boolean fail(String errorMessage) {
        if (isSuperseded()) stateRefresh.run();
        synchronized (this) {
            if (superseded || status != ExecutionStatus.RUNNING) return false;
            this.status = ExecutionStatus.FAILED;
            this.errorMessage = errorMessage;
            this.endTime = LocalDateTime.now();
            if (startTime != null) {
                this.durationMs = java.time.Duration.between(startTime, endTime).toMillis();
            }
            return true;
        }
    }

    /**
     * 记录人工暂停信号并将运行中的执行置为暂停。已暂停时重复调用只补记信号；
     * 工作线程在下一节点边界检查信号后真正停下。
     */
    public synchronized void pause() {
        if (superseded
                || (status != ExecutionStatus.RUNNING && status != ExecutionStatus.PAUSED)) {
            throw new IllegalStateException("只有运行中的执行可以暂停");
        }
        this.pauseRequested = true;
        this.status = ExecutionStatus.PAUSED;
    }

    /** 是否已收到人工暂停信号，工作线程应在节点边界停下。 */
    public boolean isPauseRequested() {
        return pauseRequested;
    }

    /** 仅补记暂停信号，不改变状态；检查点记录发现库里已暂停时使用。 */
    public void markPauseRequested() {
        this.pauseRequested = true;
    }

    /** 清除暂停信号，快速暂停/恢复原地继续时使用。 */
    public void clearPauseRequested() {
        this.pauseRequested = false;
    }

    /** 工作线程是否已开始因暂停 unwind。 */
    public boolean isPauseUnwinding() {
        return pauseUnwinding;
    }

    /** 标记工作线程开始因暂停 unwind，恢复必须等它退出后走检查点续跑。 */
    public void markPauseUnwinding() {
        this.pauseUnwinding = true;
    }

    /**
     * 将暂停中的执行翻回运行中。调用方须先完成恢复抢占，
     * 本方法只做状态与暂停标志的本地翻转，不再唤醒挂起线程。
     */
    public synchronized void resume() {
        if (status != ExecutionStatus.PAUSED) {
            throw new IllegalStateException("只有暂停中的执行可以恢复");
        }
        this.status = ExecutionStatus.RUNNING;
        this.pauseRequested = false;
        this.pauseUnwinding = false;
    }

    /**
     * 确定取消终态；已经结束的执行保持原终态。
     *
     * @return 本次调用成功确定取消终态时返回 true
     */
    public synchronized boolean cancel() {
        if (superseded || isTerminal()) return false;
        this.status = ExecutionStatus.CANCELLED;
        this.pauseRequested = false;
        this.endTime = LocalDateTime.now();
        if (startTime != null) {
            this.durationMs = java.time.Duration.between(startTime, endTime).toMillis();
        }
        return true;
    }

    /** 将权威执行快照复制到本地对象，协调多实例状态竞争。 */
    public synchronized void reconcile(Execution authoritative) {
        if (authoritative == null) throw new IllegalArgumentException("execution is required");
        if (isTerminal() && !authoritative.status.isTerminal()) return;
        // 本地已暂停而库里回到运行中，说明其他 runtime 已恢复续跑，
        // 本地副本让出所有权，写完当前检查点后退出，不再写终态。
        boolean resumedElsewhere = !isTerminal()
                && status == ExecutionStatus.PAUSED
                && authoritative.status == ExecutionStatus.RUNNING;
        if (resumedElsewhere) {
            superseded = true;
            yieldAfterCheckpoint = true;
            status = authoritative.status;
            pauseRequested = false;
            output = authoritative.output;
            errorMessage = authoritative.errorMessage;
            endTime = authoritative.endTime;
            durationMs = authoritative.durationMs;
            lastCheckpointId = authoritative.lastCheckpointId;
            return;
        }
        if (status == ExecutionStatus.RUNNING
                && authoritative.status == ExecutionStatus.RUNNING
                && (endTime != null || output != null || errorMessage != null)) {
            return;
        }
        // 库里已暂停是人工暂停信号（可能来自其他实例），本地采纳并置标志，
        // 工作线程在下一节点边界停下，不视为被接管。
        this.status = authoritative.status;
        if (authoritative.status == ExecutionStatus.PAUSED) {
            this.pauseRequested = true;
        }
        this.output = authoritative.output;
        this.errorMessage = authoritative.errorMessage;
        this.endTime = authoritative.endTime;
        this.durationMs = authoritative.durationMs;
        this.lastCheckpointId = authoritative.lastCheckpointId;
    }

    public synchronized boolean isSuperseded() {
        return superseded;
    }

    public boolean shouldYieldAfterCheckpoint() {
        return yieldAfterCheckpoint;
    }

    public void claimForLocalResume() {
        superseded = false;
        yieldAfterCheckpoint = false;
    }

    public void setStateRefresh(Runnable stateRefresh) {
        this.stateRefresh = stateRefresh == null ? () -> {} : stateRefresh;
    }

    public void refreshState() {
        stateRefresh.run();
    }

    public void checkCurrentOwnership() {
        if (isSuperseded()) stateRefresh.run();
        if (isSuperseded()) throw new IllegalStateException("执行已由其他 runtime 接管");
    }

    private boolean isTerminal() {
        return status == ExecutionStatus.COMPLETED
                || status == ExecutionStatus.FAILED
                || status == ExecutionStatus.CANCELLED;
    }

    private void requireNonTerminal() {
        if (isTerminal()) {
            throw new IllegalStateException("终态执行不能重新启动或暂停");
        }
    }

    /**
     * 追加一条节点执行记录。
     *
     * @param nodeExecution 节点开始或完成时产生的记录
     */
    public void addNodeExecution(NodeExecution nodeExecution) {
        this.nodeExecutions.add(nodeExecution);
    }

    // Getters
    /**
     * 读取执行标识。
     *
     * @return 本次执行唯一标识
     */
    public String getExecutionId() {
        return executionId;
    }

    /**
     * 读取被执行的 Agent。
     *
     * @return Agent 标识
     */
    public String getAgentId() {
        return agentId;
    }

    /**
     * 读取执行所用的 Agent 版本。
     *
     * @return Agent 版本号
     */
    public String getVersion() {
        return version;
    }

    /**
     * 读取当前生命周期状态。
     *
     * @return 当前状态
     */
    public ExecutionStatus getStatus() {
        return status;
    }

    /**
     * 读取初始输入状态。
     *
     * @return 启动图执行的输入
     */
    public Map<String, Object> getInput() {
        return input;
    }

    /**
     * 读取最终图状态。
     *
     * @return 完成时的输出；未完成时为 null
     */
    public Map<String, Object> getOutput() {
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
     * 读取发起执行的用户。
     *
     * @return 用户标识；未记录时为 null
     */
    public Long getUserId() {
        return userId;
    }

    /**
     * 读取所属会话。
     *
     * @return 会话标识；未记录时为 null
     */
    public String getSessionId() {
        return sessionId;
    }

    /**
     * 读取首次启动时间。
     *
     * @return 开始时间；未启动时为 null
     */
    public LocalDateTime getStartTime() {
        return startTime;
    }

    /**
     * 读取进入终态的时间。
     *
     * @return 结束时间；未结束时为 null
     */
    public LocalDateTime getEndTime() {
        return endTime;
    }

    /**
     * 读取已结算的耗时。
     *
     * @return 启动到终态的毫秒数；未结束时为 null
     */
    public Long getDurationMs() {
        return durationMs;
    }

    /**
     * 读取各节点执行记录（内部列表本身，调用方不应直接增删）。
     *
     * @return 按追加顺序排列的节点记录；尚无节点执行时为空列表
     */
    public List<NodeExecution> getNodeExecutions() {
        return nodeExecutions;
    }

    /**
     * 读取最近检查点指针，恢复时据此重载。
     *
     * @return 最新检查点标识；尚无检查点时为 null
     */
    public String getLastCheckpointId() {
        return lastCheckpointId;
    }

    /**
     * 记录发起执行的用户。
     *
     * @param userId 用户标识，可为 null
     */
    public void setUserId(Long userId) {
        this.userId = userId;
    }

    /**
     * 记录所属会话。
     *
     * @param sessionId 会话标识，可为 null
     */
    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    /**
     * 更新最近检查点指针，暂停恢复时据此定位续跑点。
     *
     * @param lastCheckpointId 最新检查点标识，可为 null
     */
    public void setLastCheckpointId(String lastCheckpointId) {
        this.lastCheckpointId = lastCheckpointId;
    }
}
