package com.shiyu.ai.agent.implementation.port.repository;

import com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * Agent 执行记录的持久化端口：保存状态、输入输出与最近检查点指针。
 * 暂停落库与恢复认领经状态条件更新完成，避免多实例互相覆盖。
 */
public interface AgentExecutionRepository {
    /**
     * 插入执行记录并回填生成的主键。
     *
     * @param tenantId 执行所属租户，以此参数为准
     * @param bo 待插入的执行记录
     */
    void insert(TenantId tenantId, AgentExecutionBO bo);

    /**
     * 按主键无条件更新执行记录，不做状态校验；
     * 状态流转应优先用 updateIfStatus 等条件更新。
     *
     * @param tenantId 执行所属租户，以此参数为准
     * @param bo 待更新的执行记录，以其主键定位
     */
    void update(TenantId tenantId, AgentExecutionBO bo);

    /** 按期望状态更新执行记录，避免旧 worker 覆盖并发状态变更。 */
    int updateIfStatus(TenantId tenantId, AgentExecutionBO bo, Integer expectedStatus);

    /** 按期望状态更新最近检查点，调用方仅可使用观察到的活动状态。 */
    int updateCheckpointIfStatus(
            TenantId tenantId, String executionId, String checkpointId, Integer expectedStatus);

    /**
     * 原子认领一个仍处于暂停状态且检查点指针未变化的执行，以防多个实例同时续跑。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     * @param expectedCheckpointId 读取执行记录时的检查点标识，可为 null
     * @return 本次调用成功将状态从 PAUSED 改为 RUNNING 时返回 true
     */
    boolean claimPausedForResume(
            TenantId tenantId, String executionId, String expectedCheckpointId);

    /**
     * 按执行标识查询记录，恢复与状态协调时以此为准。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     * @return 执行记录；不存在时为 null
     */
    AgentExecutionBO selectByExecutionId(TenantId tenantId, String executionId);

    /**
     * 查询某会话的全部执行，按开始时间升序。
     *
     * @param tenantId 执行所属租户
     * @param sessionId 会话标识
     * @return 执行记录列表；无记录时为空列表
     */
    List<AgentExecutionBO> selectBySessionId(TenantId tenantId, String sessionId);

    /**
     * 查询当前租户中指定用户的执行，独立于会话 ID。
     *
     * @param tenantId 执行所属租户
     * @param userId 执行所属用户
     * @param limit 最大返回条数
     * @return 按开始时间倒序排列的执行
     */
    List<AgentExecutionBO> selectByUserId(TenantId tenantId, long userId, int limit);

    /**
     * 查询某 Agent 最近的执行，按开始时间倒序。
     *
     * @param tenantId 执行所属租户
     * @param agentId Agent 业务标识
     * @param limit 最多返回条数，实际钳制在 1 到 100 之间
     * @return 执行记录列表；无记录时为空列表
     */
    List<AgentExecutionBO> selectByAgentId(TenantId tenantId, String agentId, int limit);

    /**
     * 查询租户内指定用户的 Agent 执行记录，并对结果应用数量限制。
     *
     * @param tenantId 记录所属租户
     * @param agentId 待查询执行记录的 Agent 标识
     * @param userId 执行记录所属用户标识
     * @param limit 最多返回的记录数
     * @return 按仓储顺序排列的匹配执行记录
     */
    List<AgentExecutionBO> selectByAgentIdAndUserId(
            TenantId tenantId, String agentId, long userId, int limit);
}
