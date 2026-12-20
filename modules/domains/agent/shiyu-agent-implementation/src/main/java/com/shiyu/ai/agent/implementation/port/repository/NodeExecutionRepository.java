package com.shiyu.ai.agent.implementation.port.repository;

import com.shiyu.ai.agent.implementation.domain.model.NodeExecutionBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 节点执行记录的持久化端口，按租户隔离。
 */
public interface NodeExecutionRepository {
    /**
     * 插入节点执行记录并回填生成的主键。
     *
     * @param tenantId 记录所属租户，以此参数为准
     * @param bo 待插入的节点执行记录
     */
    void insert(TenantId tenantId, NodeExecutionBO bo);

    /**
     * 按主键更新节点执行记录（限定租户），节点完成或失败后回写状态与耗时。
     *
     * @param tenantId 记录所属租户，以此参数为准
     * @param bo 待更新的节点执行记录，以其主键定位
     */
    void update(TenantId tenantId, NodeExecutionBO bo);

    /**
     * 查询某执行的全部节点执行记录，按开始时间升序。
     *
     * @param tenantId 执行所属租户
     * @param executionId 执行标识
     * @return 节点记录列表；无记录时为空列表
     */
    List<NodeExecutionBO> selectByExecutionId(TenantId tenantId, String executionId);
}
