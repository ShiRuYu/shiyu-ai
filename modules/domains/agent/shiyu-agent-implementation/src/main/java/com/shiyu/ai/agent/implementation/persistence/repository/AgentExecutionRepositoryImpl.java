package com.shiyu.ai.agent.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.agent.implementation.domain.enums.AgentExecutionStatus;
import com.shiyu.ai.agent.implementation.domain.model.AgentExecutionBO;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AgentExecutionDO;
import com.shiyu.ai.agent.implementation.persistence.mapper.AgentExecutionMapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * agent_execution 表仓储：执行记录的写入、状态流转与按会话/智能体/用户查询；查询恒带 tenant_id 条件，写入强制以传入 tenantId 覆写记录。
 * 普通 update 按 tenant_id+id 条件更新（与 NodeExecutionRepositoryImpl 一致，跨租户行不被改动，租户或 id 缺失抛 IllegalArgumentException）、无状态守卫；updateIfStatus 是 CAS 更新，条件为 tenant_id+execution_id+status=期望值且 status 在运行中/已暂停之内，返回影响行数；updateCheckpointIfStatus 在 status 等于期望值时才更新 lastCheckpointId。
 * claimPausedForResume 原子地把已暂停且 lastCheckpointId 与期望一致（期望为 null 时要求该列为 NULL）的记录置为运行中，恰好更新 1 行才返回 true，用于防并发重复恢复。按 sessionId 查询按 startTime 升序不限量；按 agentId、userId 或两者查询按 startTime 倒序，limit 钳制在 1 到 100 之间。
 */
@Component
public class AgentExecutionRepositoryImpl
        implements com.shiyu.ai.agent.implementation.port.repository.AgentExecutionRepository {

    /**
     * agent_execution 表 Mapper，执行写入、状态 CAS 更新与历史查询经此执行。
     */
    @Resource private AgentExecutionMapper agentExecutionMapper;

    @Override
    public void insert(TenantId tenantId, AgentExecutionBO bo) {
        AgentExecutionDO execution = MapstructUtils.convert(bo, AgentExecutionDO.class);
        execution.setTenantId(tenantId.value());
        agentExecutionMapper.insertSelective(execution);
        bo.setId(execution.getId());
    }

    @Override
    public void update(TenantId tenantId, AgentExecutionBO bo) {
        if (tenantId == null || bo == null || bo.getId() == null) {
            throw new IllegalArgumentException("execution tenant and ID are required");
        }
        AgentExecutionDO execution = MapstructUtils.convert(bo, AgentExecutionDO.class);
        execution.setTenantId(tenantId.value());
        QueryWrapper query = new QueryWrapper();
        query.eq(AgentExecutionDO::getTenantId, tenantId.value());
        query.eq(AgentExecutionDO::getId, bo.getId());
        agentExecutionMapper.updateByQuery(execution, query);
    }

    @Override
    public int updateIfStatus(TenantId tenantId, AgentExecutionBO bo, Integer expectedStatus) {
        if (tenantId == null || bo == null || bo.getExecutionId() == null
                || bo.getExecutionId().isBlank() || expectedStatus == null) {
            throw new IllegalArgumentException("execution tenant, ID, and expected status are required");
        }
        AgentExecutionDO update = MapstructUtils.convert(bo, AgentExecutionDO.class);
        update.setTenantId(tenantId.value());
        QueryWrapper query = new QueryWrapper();
        query.eq(AgentExecutionDO::getTenantId, tenantId.value());
        query.eq(AgentExecutionDO::getExecutionId, bo.getExecutionId());
        query.eq(AgentExecutionDO::getStatus, expectedStatus);
        query.in(
                AgentExecutionDO::getStatus,
                AgentExecutionStatus.RUNNING.getCode(),
                AgentExecutionStatus.PAUSED.getCode());
        return agentExecutionMapper.updateByQuery(update, query);
    }

    @Override
    public int updateCheckpointIfStatus(
            TenantId tenantId, String executionId, String checkpointId, Integer expectedStatus) {
        if (tenantId == null || executionId == null || executionId.isBlank()
                || expectedStatus == null) {
            throw new IllegalArgumentException("execution tenant, ID, and expected status are required");
        }
        AgentExecutionDO update = new AgentExecutionDO();
        update.setTenantId(tenantId.value());
        update.setLastCheckpointId(checkpointId);
        QueryWrapper query = new QueryWrapper();
        query.eq(AgentExecutionDO::getTenantId, tenantId.value());
        query.eq(AgentExecutionDO::getExecutionId, executionId);
        query.eq(AgentExecutionDO::getStatus, expectedStatus);
        return agentExecutionMapper.updateByQuery(update, query);
    }

    @Override
    public boolean claimPausedForResume(
            TenantId tenantId, String executionId, String expectedCheckpointId) {
        if (tenantId == null || executionId == null || executionId.isBlank()) {
            throw new IllegalArgumentException("execution tenant and ID are required");
        }
        QueryWrapper query = new QueryWrapper();
        query.eq(AgentExecutionDO::getTenantId, tenantId.value());
        query.eq(AgentExecutionDO::getExecutionId, executionId);
        query.eq(AgentExecutionDO::getStatus, AgentExecutionStatus.PAUSED.getCode());
        if (expectedCheckpointId == null) {
            query.isNull(AgentExecutionDO::getLastCheckpointId);
        } else {
            query.eq(AgentExecutionDO::getLastCheckpointId, expectedCheckpointId);
        }
        AgentExecutionDO update = new AgentExecutionDO();
        update.setStatus(AgentExecutionStatus.RUNNING.getCode());
        return agentExecutionMapper.updateByQuery(update, query) == 1;
    }

    @Override
    public AgentExecutionBO selectByExecutionId(TenantId tenantId, String executionId) {
        QueryWrapper qw = new QueryWrapper();
        qw.eq(AgentExecutionDO::getTenantId, tenantId.value());
        qw.eq(AgentExecutionDO::getExecutionId, executionId);
        AgentExecutionDO d = agentExecutionMapper.selectOneByQuery(qw);
        return MapstructUtils.convert(d, AgentExecutionBO.class);
    }

    @Override
    public List<AgentExecutionBO> selectBySessionId(TenantId tenantId, String sessionId) {
        QueryWrapper qw = new QueryWrapper();
        qw.eq(AgentExecutionDO::getTenantId, tenantId.value());
        qw.eq(AgentExecutionDO::getSessionId, sessionId);
        qw.orderBy(AgentExecutionDO::getStartTime, true);
        List<AgentExecutionDO> doList = agentExecutionMapper.selectListByQuery(qw);
        return MapstructUtils.convert(doList, AgentExecutionBO.class);
    }

    @Override
    public List<AgentExecutionBO> selectByAgentId(TenantId tenantId, String agentId, int limit) {
        QueryWrapper qw = new QueryWrapper();
        qw.eq(AgentExecutionDO::getTenantId, tenantId.value());
        qw.eq(AgentExecutionDO::getAgentId, agentId);
        qw.orderBy(AgentExecutionDO::getStartTime, false);
        qw.limit(Math.max(1, Math.min(limit, 100)));
        List<AgentExecutionDO> doList = agentExecutionMapper.selectListByQuery(qw);
        return MapstructUtils.convert(doList, AgentExecutionBO.class);
    }

    @Override
    public List<AgentExecutionBO> selectByUserId(TenantId tenantId, long userId, int limit) {
        QueryWrapper qw = new QueryWrapper();
        qw.eq(AgentExecutionDO::getTenantId, tenantId.value());
        qw.eq(AgentExecutionDO::getUserId, userId);
        qw.orderBy(AgentExecutionDO::getStartTime, false);
        qw.limit(Math.max(1, Math.min(limit, 100)));
        return MapstructUtils.convert(
                agentExecutionMapper.selectListByQuery(qw), AgentExecutionBO.class);
    }

    @Override
    public List<AgentExecutionBO> selectByAgentIdAndUserId(
            TenantId tenantId, String agentId, long userId, int limit) {
        QueryWrapper qw = new QueryWrapper();
        qw.eq(AgentExecutionDO::getTenantId, tenantId.value());
        qw.eq(AgentExecutionDO::getAgentId, agentId);
        qw.eq(AgentExecutionDO::getUserId, userId);
        qw.orderBy(AgentExecutionDO::getStartTime, false);
        qw.limit(Math.max(1, Math.min(limit, 100)));
        return MapstructUtils.convert(
                agentExecutionMapper.selectListByQuery(qw), AgentExecutionBO.class);
    }
}
