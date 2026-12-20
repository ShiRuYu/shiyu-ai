package com.shiyu.ai.agent.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.agent.implementation.domain.model.NodeExecutionBO;
import com.shiyu.ai.agent.implementation.persistence.dataobject.NodeExecutionDO;
import com.shiyu.ai.agent.implementation.persistence.mapper.NodeExecutionMapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * agent_node_execution 表仓储：节点运行记录的写入、更新与按执行查询。
 * 每个方法先经 TenantScope.requireMatches 校验租户上下文并强制覆写 tenantId；insert 回填自增 id，update 按 tenant_id+id 条件更新（不校验影响行数），selectByExecutionId 按 tenant_id+execution_id 查询并按 startTime 升序返回。
 */
@Component
public class NodeExecutionRepositoryImpl
        implements com.shiyu.ai.agent.implementation.port.repository.NodeExecutionRepository {

    /**
     * agent_node_execution 表 Mapper，节点记录写入、条件更新与查询经此执行。
     */
    @Resource private NodeExecutionMapper nodeExecutionMapper;

    public void insert(TenantId tenantId, NodeExecutionBO bo) {
        requireTenant(tenantId);
        bo.setTenantId(tenantId.value());
        NodeExecutionDO d = MapstructUtils.convert(bo, NodeExecutionDO.class);
        d.setTenantId(tenantId.value());
        nodeExecutionMapper.insertSelective(d);
        bo.setId(d.getId());
    }

    public void update(TenantId tenantId, NodeExecutionBO bo) {
        requireTenant(tenantId);
        NodeExecutionDO d = MapstructUtils.convert(bo, NodeExecutionDO.class);
        d.setTenantId(tenantId.value());
        QueryWrapper query =
                QueryWrapper.create()
                        .eq(NodeExecutionDO::getTenantId, tenantId.value())
                        .eq(NodeExecutionDO::getId, bo.getId());
        nodeExecutionMapper.updateByQuery(d, query);
    }

    public List<NodeExecutionBO> selectByExecutionId(TenantId tenantId, String executionId) {
        requireTenant(tenantId);
        QueryWrapper qw = new QueryWrapper();
        qw.eq(NodeExecutionDO::getTenantId, tenantId.value());
        qw.eq(NodeExecutionDO::getExecutionId, executionId);
        qw.orderBy(NodeExecutionDO::getStartTime, true);
        List<NodeExecutionDO> doList = nodeExecutionMapper.selectListByQuery(qw);
        return MapstructUtils.convert(doList, NodeExecutionBO.class);
    }

    private static void requireTenant(TenantId tenantId) {
        TenantScope.requireMatches(tenantId);
    }
}
