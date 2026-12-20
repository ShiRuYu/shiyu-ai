package com.shiyu.ai.agent.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.agent.implementation.persistence.mapper.AgentDefMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

/**
 * agent_def 表的计数仓储，仅提供 countByTenantId 一个方法。
 * 按 tenant_id 等值且 del_flag=0 统计本租户未删除的智能体定义数；tenantId 为 null 时抛 IllegalArgumentException，不做租户上下文一致性校验。
 */
@Component
public class AgentDefRepositoryImpl
        implements com.shiyu.ai.agent.implementation.port.repository.AgentDefRepository {

    /**
     * agent_def 表 Mapper，租户内定义计数经此执行。
     */
    @Resource private AgentDefMapper agentDefMapper;

    public long countByTenantId(TenantId tenantId) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId must not be null");
        }
        return agentDefMapper.selectCountByQuery(
                new QueryWrapper().eq("tenant_id", tenantId.value()).eq("del_flag", 0));
    }
}
