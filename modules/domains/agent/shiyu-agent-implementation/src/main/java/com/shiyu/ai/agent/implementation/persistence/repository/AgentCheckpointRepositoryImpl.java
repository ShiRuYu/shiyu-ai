package com.shiyu.ai.agent.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.agent.implementation.domain.model.AgentCheckpointBO;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AgentCheckpointDO;
import com.shiyu.ai.agent.implementation.persistence.mapper.AgentCheckpointMapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * agent_checkpoint 表仓储：检查点快照的写入、按标识/执行查询与物理删除。
 * 每个方法先经 TenantScope.requireMatches 校验传入 tenantId 与当前租户上下文一致，查询与删除条件恒带 tenant_id；insert 强制以传入 tenantId 覆写记录并回填自增 id。
 * selectLatestByExecutionId 按 create_time、id 双倒序 limit 1 取最近快照，listByExecutionId 按 create_time、id 双升序返回全部快照；deleteByCheckpointId/deleteByExecutionId 为物理删除。
 */
@Component
public class AgentCheckpointRepositoryImpl
        implements com.shiyu.ai.agent.implementation.port.repository.AgentCheckpointRepository {

    /**
     * agent_checkpoint 表 Mapper，快照写入、查询与物理删除经此执行。
     */
    @Resource private AgentCheckpointMapper agentCheckpointMapper;

    public void insert(TenantId tenantId, AgentCheckpointBO checkpoint) {
        requireTenant(tenantId);
        if (checkpoint == null) throw new IllegalArgumentException("checkpoint must not be null");
        checkpoint.setTenantId(tenantId.value());
        AgentCheckpointDO data = MapstructUtils.convert(checkpoint, AgentCheckpointDO.class);
        agentCheckpointMapper.insertSelective(data);
        checkpoint.setId(data.getId());
    }

    public AgentCheckpointBO selectByCheckpointId(TenantId tenantId, String checkpointId) {
        return MapstructUtils.convert(
                agentCheckpointMapper.selectOneByQuery(
                        scope(tenantId).eq("checkpoint_id", checkpointId)),
                AgentCheckpointBO.class);
    }

    public AgentCheckpointBO selectLatestByExecutionId(TenantId tenantId, String executionId) {
        QueryWrapper qw = scope(tenantId);
        qw.eq("execution_id", executionId);
        qw.orderBy("create_time", false);
        qw.orderBy("id", false);
        qw.limit(1);
        return MapstructUtils.convert(
                agentCheckpointMapper.selectOneByQuery(qw), AgentCheckpointBO.class);
    }

    public void deleteByCheckpointId(TenantId tenantId, String checkpointId) {
        agentCheckpointMapper.deleteByQuery(scope(tenantId).eq("checkpoint_id", checkpointId));
    }

    public void deleteByExecutionId(TenantId tenantId, String executionId) {
        agentCheckpointMapper.deleteByQuery(scope(tenantId).eq("execution_id", executionId));
    }

    public List<AgentCheckpointBO> listByExecutionId(TenantId tenantId, String executionId) {
        QueryWrapper qw = scope(tenantId);
        qw.eq("execution_id", executionId);
        qw.orderBy("create_time", true);
        qw.orderBy("id", true);
        return MapstructUtils.convert(
                agentCheckpointMapper.selectListByQuery(qw), AgentCheckpointBO.class);
    }

    private QueryWrapper scope(TenantId tenantId) {
        requireTenant(tenantId);
        return new QueryWrapper().eq("tenant_id", tenantId.value());
    }

    private void requireTenant(TenantId tenantId) {
        TenantScope.requireMatches(tenantId);
    }
}
