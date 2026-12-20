package com.shiyu.ai.agent.implementation.port.repository;

import com.shiyu.ai.agent.implementation.domain.model.AgentCheckpointBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 检查点表的持久化端口：按租户隔离，保存节点完成后的状态快照，
 * 恢复时取最新一条重载状态续跑；删除为物理删除。
 */
public interface AgentCheckpointRepository {
    /**
     * 插入一条检查点记录并回填生成的主键。
     *
     * @param tenantId 检查点所属租户，以此参数为准
     * @param checkpoint 待插入记录，含执行、节点与状态 JSON
     */
    void insert(TenantId tenantId, AgentCheckpointBO checkpoint);

    /**
     * 按检查点标识查询记录。
     *
     * @param tenantId 检查点所属租户
     * @param checkpointId 检查点标识
     * @return 检查点记录；不存在时为 null
     */
    AgentCheckpointBO selectByCheckpointId(TenantId tenantId, String checkpointId);

    /**
     * 查询某执行最新一条检查点（创建时间、主键倒序取一），作为恢复续跑起点。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     * @return 最新检查点记录；无检查点时为 null
     */
    AgentCheckpointBO selectLatestByExecutionId(TenantId tenantId, String executionId);

    /**
     * 按标识物理删除检查点记录。
     *
     * @param tenantId 检查点所属租户
     * @param checkpointId 检查点标识
     */
    void deleteByCheckpointId(TenantId tenantId, String checkpointId);

    /**
     * 物理删除某执行的全部检查点记录。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     */
    void deleteByExecutionId(TenantId tenantId, String executionId);

    /**
     * 查询某执行的全部检查点记录。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     * @return 按创建时间与主键升序排列的记录；无记录时为空列表
     */
    List<AgentCheckpointBO> listByExecutionId(TenantId tenantId, String executionId);
}
