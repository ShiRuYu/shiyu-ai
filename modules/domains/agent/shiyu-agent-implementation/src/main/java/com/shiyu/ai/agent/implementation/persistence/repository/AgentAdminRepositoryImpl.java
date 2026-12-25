package com.shiyu.ai.agent.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.agent.implementation.domain.model.AgentDefBO;
import com.shiyu.ai.agent.implementation.domain.model.AgentVersionBO;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AgentDefDO;
import com.shiyu.ai.agent.implementation.persistence.dataobject.AgentVersionDO;
import com.shiyu.ai.agent.implementation.persistence.mapper.AgentDefMapper;
import com.shiyu.ai.agent.implementation.persistence.mapper.AgentVersionMapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 智能体定义与版本的管理端仓储，同时操作 agent_def 与 agent_version 两表；所有查询都带 tenantId 与 delFlag=0，只见本租户未删除数据。
 * selectPage 按 name 模糊、status 精确过滤（传 null 不加条件），pageNo 与 pageSize 均非空时才 limit 分页且不排序，返回总数与当页列表；selectAllActive 只取 status=1 并按 name 升序；版本列表按 createTime 倒序。
 * create/createVersion 用 insertSelective 写入并回填自增 id 与 tenantId；update/updateVersion 先按 tenantId+id+delFlag=0 查存在性，不存在或已逻辑删除抛 IllegalStateException，再按 tenantId+id+delFlag=0 条件更新且不写入 delFlag（只改业务字段，不复活已删记录）；写入影响行数为 0 同样抛异常。delete 系列为逻辑删除（delFlag 置 1），记录不存在时静默返回，可重复调用。lockAgentDefinition 以 FOR UPDATE 串行化版本生命周期，transitionVersionStatus/updateCurrentVersion 为带期望值条件的 CAS 更新，影响 0 行返回 false。
 */
@Component
public class AgentAdminRepositoryImpl
        implements com.shiyu.ai.agent.implementation.port.repository.AgentAdminRepository {

    /**
     * agent_def 表 Mapper，定义分页、查询与逻辑删除经此执行。
     */
    @Resource private AgentDefMapper agentDefMapper;

    /**
     * agent_version 表 Mapper，版本列表、查询与逻辑删除经此执行。
     */
    @Resource private AgentVersionMapper agentVersionMapper;

    @Override
    public PageData<AgentDefBO> selectPage(
            TenantId tenantId, Number pageNo, Number pageSize, String name, Integer status) {
        QueryWrapper count =
                QueryWrapper.create()
                        .eq(AgentDefDO::getTenantId, tenantId.value())
                        .eq(AgentDefDO::getDelFlag, 0);
        if (org.apache.commons.lang3.StringUtils.isNotBlank(name))
            count.like(AgentDefDO::getName, name);
        if (status != null) count.eq(AgentDefDO::getStatus, status);
        long total = agentDefMapper.selectCountByQuery(count);
        QueryWrapper query =
                QueryWrapper.create()
                        .eq(AgentDefDO::getTenantId, tenantId.value())
                        .eq(AgentDefDO::getDelFlag, 0);
        if (org.apache.commons.lang3.StringUtils.isNotBlank(name))
            query.like(AgentDefDO::getName, name);
        if (status != null) query.eq(AgentDefDO::getStatus, status);
        if (pageNo != null && pageSize != null)
            query.limit((pageNo.longValue() - 1) * pageSize.longValue(), pageSize.longValue());
        return new PageData<>(
                MapstructUtils.convert(agentDefMapper.selectListByQuery(query), AgentDefBO.class),
                total);
    }

    @Override
    public AgentDefBO selectById(TenantId tenantId, Long id) {
        QueryWrapper query =
                QueryWrapper.create()
                        .eq(AgentDefDO::getTenantId, tenantId.value())
                        .eq(AgentDefDO::getId, id)
                        .eq(AgentDefDO::getDelFlag, 0);
        return MapstructUtils.convert(agentDefMapper.selectOneByQuery(query), AgentDefBO.class);
    }

    @Override
    public AgentDefBO selectByAgentId(TenantId tenantId, String agentId) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(AgentDefDO::getTenantId, tenantId.value());
        queryWrapper.eq(AgentDefDO::getAgentId, agentId);
        queryWrapper.eq(AgentDefDO::getDelFlag, 0);
        return MapstructUtils.convert(
                agentDefMapper.selectOneByQuery(queryWrapper), AgentDefBO.class);
    }

    @Override
    public List<AgentDefBO> selectAllActive(TenantId tenantId) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(AgentDefDO::getTenantId, tenantId.value());
        queryWrapper.eq(AgentDefDO::getDelFlag, 0);
        queryWrapper.eq(AgentDefDO::getStatus, 1);
        queryWrapper.orderBy(AgentDefDO::getName, true);
        return MapstructUtils.convert(
                agentDefMapper.selectListByQuery(queryWrapper), AgentDefBO.class);
    }

    @Override
    public AgentDefBO create(TenantId tenantId, AgentDefBO agentDefBO) {
        AgentDefDO data = MapstructUtils.convert(agentDefBO, AgentDefDO.class);
        data.setTenantId(tenantId.value());
        requireAffected(agentDefMapper.insertSelective(data), "create agent definition");
        agentDefBO.setTenantId(tenantId.value());
        agentDefBO.setId(data.getId());
        return agentDefBO;
    }

    @Override
    public AgentDefBO update(TenantId tenantId, AgentDefBO agentDefBO) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(AgentDefDO::getTenantId, tenantId.value());
        queryWrapper.eq(AgentDefDO::getId, agentDefBO.getId());
        queryWrapper.eq(AgentDefDO::getDelFlag, 0);
        if (agentDefMapper.selectOneByQuery(queryWrapper) == null) {
            throw new IllegalStateException("Agent definition does not exist in actor tenant");
        }
        AgentDefDO update = MapstructUtils.convert(agentDefBO, AgentDefDO.class);
        update.setTenantId(tenantId.value());
        update.setDelFlag(null);
        QueryWrapper updateQuery = new QueryWrapper();
        updateQuery.eq(AgentDefDO::getTenantId, tenantId.value());
        updateQuery.eq(AgentDefDO::getId, agentDefBO.getId());
        updateQuery.eq(AgentDefDO::getDelFlag, 0);
        requireAffected(
                agentDefMapper.updateByQuery(update, updateQuery), "update agent definition");
        return agentDefBO;
    }

    @Override
    public void deleteById(TenantId tenantId, Long id) {
        QueryWrapper query =
                QueryWrapper.create()
                        .eq(AgentDefDO::getTenantId, tenantId.value())
                        .eq(AgentDefDO::getId, id);
        AgentDefDO data = agentDefMapper.selectOneByQuery(query);
        if (data != null) {
            data.setDelFlag(1);
            requireAffected(agentDefMapper.update(data), "delete agent definition");
        }
    }

    @Override
    public void deleteByAgentId(TenantId tenantId, String agentId) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(AgentDefDO::getTenantId, tenantId.value());
        queryWrapper.eq(AgentDefDO::getAgentId, agentId);
        queryWrapper.eq(AgentDefDO::getDelFlag, 0);
        AgentDefDO definition = agentDefMapper.selectOneByQuery(queryWrapper);
        if (definition != null) {
            definition.setDelFlag(1);
            requireAffected(agentDefMapper.update(definition), "delete agent definition");
        }
    }

    @Override
    public List<AgentVersionBO> selectVersionsByAgentId(TenantId tenantId, String agentId) {
        QueryWrapper query =
                QueryWrapper.create()
                        .eq(AgentVersionDO::getTenantId, tenantId.value())
                        .eq(AgentVersionDO::getAgentId, agentId)
                        .eq(AgentVersionDO::getDelFlag, 0)
                        .orderBy(AgentVersionDO::getCreateTime, false);
        return MapstructUtils.convert(
                agentVersionMapper.selectListByQuery(query), AgentVersionBO.class);
    }

    @Override
    public AgentVersionBO selectVersionById(TenantId tenantId, Long versionId) {
        QueryWrapper query =
                QueryWrapper.create()
                        .eq(AgentVersionDO::getTenantId, tenantId.value())
                        .eq(AgentVersionDO::getId, versionId)
                        .eq(AgentVersionDO::getDelFlag, 0);
        return MapstructUtils.convert(
                agentVersionMapper.selectOneByQuery(query), AgentVersionBO.class);
    }

    @Override
    public AgentVersionBO selectVersionByAgentIdAndNumber(
            TenantId tenantId, String agentId, String versionNumber) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(AgentVersionDO::getTenantId, tenantId.value());
        queryWrapper.eq(AgentVersionDO::getAgentId, agentId);
        queryWrapper.eq(AgentVersionDO::getVersionNumber, versionNumber);
        queryWrapper.eq(AgentVersionDO::getDelFlag, 0);
        return MapstructUtils.convert(
                agentVersionMapper.selectOneByQuery(queryWrapper), AgentVersionBO.class);
    }

    @Override
    public AgentVersionBO createVersion(TenantId tenantId, AgentVersionBO versionBO) {
        AgentVersionDO data = MapstructUtils.convert(versionBO, AgentVersionDO.class);
        data.setTenantId(tenantId.value());
        requireAffected(agentVersionMapper.insertSelective(data), "create agent version");
        versionBO.setTenantId(tenantId.value());
        versionBO.setId(data.getId());
        return versionBO;
    }

    @Override
    public AgentVersionBO updateVersion(TenantId tenantId, AgentVersionBO versionBO) {
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq(AgentVersionDO::getTenantId, tenantId.value());
        queryWrapper.eq(AgentVersionDO::getId, versionBO.getId());
        queryWrapper.eq(AgentVersionDO::getDelFlag, 0);
        if (agentVersionMapper.selectOneByQuery(queryWrapper) == null) {
            throw new IllegalStateException("Agent version does not exist in actor tenant");
        }
        AgentVersionDO update = MapstructUtils.convert(versionBO, AgentVersionDO.class);
        update.setTenantId(tenantId.value());
        update.setDelFlag(null);
        QueryWrapper updateQuery = new QueryWrapper();
        updateQuery.eq(AgentVersionDO::getTenantId, tenantId.value());
        updateQuery.eq(AgentVersionDO::getId, versionBO.getId());
        updateQuery.eq(AgentVersionDO::getDelFlag, 0);
        requireAffected(
                agentVersionMapper.updateByQuery(update, updateQuery), "update agent version");
        return versionBO;
    }

    @Override
    public boolean lockAgentDefinition(TenantId tenantId, String agentId) {
        return agentDefMapper.lockAgentDefinition(tenantId.value(), agentId) != null;
    }

    @Override
    public boolean transitionVersionStatus(
            TenantId tenantId, Long versionId, Integer expectedStatus, Integer newStatus) {
        AgentVersionDO update = new AgentVersionDO();
        update.setStatus(newStatus);
        update.setUpdateTime(LocalDateTime.now());
        QueryWrapper updateQuery = new QueryWrapper();
        updateQuery.eq(AgentVersionDO::getTenantId, tenantId.value());
        updateQuery.eq(AgentVersionDO::getId, versionId);
        updateQuery.eq(AgentVersionDO::getDelFlag, 0);
        // CAS 条件：状态已被并发改走时影响 0 行，调用方据此回滚。
        updateQuery.eq(AgentVersionDO::getStatus, expectedStatus);
        return agentVersionMapper.updateByQuery(update, updateQuery) == 1;
    }

    @Override
    public boolean updateCurrentVersion(
            TenantId tenantId,
            String agentId,
            String expectedCurrentVersion,
            String newCurrentVersion) {
        AgentDefDO update = new AgentDefDO();
        update.setCurrentVersion(newCurrentVersion);
        update.setUpdateTime(LocalDateTime.now());
        QueryWrapper updateQuery = new QueryWrapper();
        updateQuery.eq(AgentDefDO::getTenantId, tenantId.value());
        updateQuery.eq(AgentDefDO::getAgentId, agentId);
        updateQuery.eq(AgentDefDO::getDelFlag, 0);
        // CAS 条件：current_version 已被并发切换时影响 0 行。
        if (expectedCurrentVersion == null) {
            updateQuery.isNull(AgentDefDO::getCurrentVersion);
        } else {
            updateQuery.eq(AgentDefDO::getCurrentVersion, expectedCurrentVersion);
        }
        return agentDefMapper.updateByQuery(update, updateQuery) == 1;
    }

    @Override
    public void deleteVersionById(TenantId tenantId, Long versionId) {
        QueryWrapper query =
                QueryWrapper.create()
                        .eq(AgentVersionDO::getTenantId, tenantId.value())
                        .eq(AgentVersionDO::getId, versionId);
        AgentVersionDO data = agentVersionMapper.selectOneByQuery(query);
        if (data != null) {
            data.setDelFlag(1);
            requireAffected(agentVersionMapper.update(data), "delete agent version");
        }
    }

    private static void requireAffected(int rows, String operation) {
        if (rows < 1) {
            throw new IllegalStateException(operation + " affected no rows");
        }
    }
}
