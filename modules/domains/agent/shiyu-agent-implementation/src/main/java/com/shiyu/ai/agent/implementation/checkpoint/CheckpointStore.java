package com.shiyu.ai.agent.implementation.checkpoint;

import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 检查点存储端口：按租户保存、加载与清理执行检查点，
 * 恢复时以最新检查点重载图状态续跑。
 */
public interface CheckpointStore {

    /**
     * 保存一个检查点；同一执行可保留多个，恢复时取最新者。
     *
     * @param tenantId 检查点所属租户
     * @param checkpoint 待保存的检查点，含已完成节点、下一节点与状态
     */
    void save(TenantId tenantId, Checkpoint checkpoint);

    /**
     * 按标识加载检查点。
     *
     * @param tenantId 检查点所属租户
     * @param checkpointId 检查点标识
     * @return 检查点；不存在时为 null
     */
    Checkpoint load(TenantId tenantId, String checkpointId);

    /**
     * 加载某执行最近保存的检查点，供暂停恢复时重载状态续跑。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     * @return 最新检查点；该执行尚无检查点时为 null
     */
    Checkpoint loadByExecutionId(TenantId tenantId, String executionId);

    /**
     * 按标识删除单个检查点。
     *
     * @param tenantId 检查点所属租户
     * @param checkpointId 检查点标识
     */
    void delete(TenantId tenantId, String checkpointId);

    /**
     * 删除某执行的全部检查点，执行结束清理时调用。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     */
    void deleteByExecutionId(TenantId tenantId, String executionId);

    /**
     * 列出某执行的全部检查点。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     * @return 按保存先后排列的检查点；无记录时为空列表
     */
    List<Checkpoint> listByExecutionId(TenantId tenantId, String executionId);
}
