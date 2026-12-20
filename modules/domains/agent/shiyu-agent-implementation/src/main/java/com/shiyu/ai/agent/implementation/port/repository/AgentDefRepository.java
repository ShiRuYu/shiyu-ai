package com.shiyu.ai.agent.implementation.port.repository;

import com.shiyu.ai.kernel.context.TenantId;

/**
 * Agent 定义的只读统计端口。
 */
public interface AgentDefRepository {
    /**
     * 统计租户内未逻辑删除的 Agent 定义数量。
     *
     * @param tenantId 待统计的租户，不能为 null
     * @return 定义数量
     */
    long countByTenantId(TenantId tenantId);
}
