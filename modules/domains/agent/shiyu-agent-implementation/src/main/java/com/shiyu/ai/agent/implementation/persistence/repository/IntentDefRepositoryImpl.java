package com.shiyu.ai.agent.implementation.persistence.repository;

import cn.hutool.json.JSONUtil;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.agent.implementation.domain.model.IntentDefBO;
import com.shiyu.ai.agent.implementation.persistence.dataobject.IntentDefDO;
import com.shiyu.ai.agent.implementation.persistence.mapper.IntentDefMapper;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * agent_intent_def 表仓储：意图定义的分页管理查询、运行时匹配查询与增删改；每个方法先经 TenantScope.requireMatches 校验租户上下文。
 * selectPage 带 tenantId+delFlag=0，agentId/category 精确、name/code 模糊（传 null 不加条件），按 priority 升序，pageNo 与 pageSize 均非空时才分页；selectByAgentId/selectByCategory/selectAllOptions 只取 enabled='1'、status=1、delFlag=0 并按 priority 升序，前两者还包含 agent_id='default' 的全局意图；selectById 只按 tenantId+id 查，不过滤 delFlag 与 enabled。
 * BO 与 DO 手工互转：examples、slots、parameterMapping、slotDefaults 序列化为 JSON 文本，requireSlotFilling、enabled 在布尔与 '1'/'0' 间转换。create 时 status 未给默认 1、delFlag 置 0；update 只改业务字段——status 以 BO 为准（未给则不写、保留原值，不强制启用），不写入 delFlag 且条件带 delFlag=0，不复活已删记录。update 按 tenantId+id+delFlag=0 条件更新但不校验影响行数；deleteById 为物理删除，deleteByIds 逐条循环删除而非批量 IN。
 */
@Component
public class IntentDefRepositoryImpl
        implements com.shiyu.ai.agent.implementation.port.repository.IntentDefRepository {

    /**
     * agent_intent_def 表 Mapper，意图分页、匹配查询与增删改经此执行。
     */
    @Resource private IntentDefMapper intentDefMapper;

    public PageData<IntentDefBO> selectPage(
            TenantId tenantId,
            Number pageNo,
            Number pageSize,
            String agentId,
            String name,
            String code,
            String category) {
        requireTenant(tenantId);
        QueryWrapper countWrapper = new QueryWrapper();
        countWrapper
                .eq(IntentDefDO::getTenantId, tenantId.value())
                .eq(IntentDefDO::getDelFlag, 0);
        if (agentId != null) countWrapper.eq(IntentDefDO::getAgentId, agentId);
        if (name != null) countWrapper.like(IntentDefDO::getName, name);
        if (code != null) countWrapper.like(IntentDefDO::getCode, code);
        if (category != null) countWrapper.eq(IntentDefDO::getCategory, category);
        long count = intentDefMapper.selectCountByQuery(countWrapper);

        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper
                .eq(IntentDefDO::getTenantId, tenantId.value())
                .eq(IntentDefDO::getDelFlag, 0);
        if (agentId != null) queryWrapper.eq(IntentDefDO::getAgentId, agentId);
        if (name != null) queryWrapper.like(IntentDefDO::getName, name);
        if (code != null) queryWrapper.like(IntentDefDO::getCode, code);
        if (category != null) queryWrapper.eq(IntentDefDO::getCategory, category);
        queryWrapper.orderBy(IntentDefDO::getPriority, true);
        if (pageNo != null && pageSize != null) {
            queryWrapper.limit(
                    (pageNo.longValue() - 1) * pageSize.longValue(), pageSize.longValue());
        }

        List<IntentDefDO> doList = intentDefMapper.selectListByQuery(queryWrapper);
        List<IntentDefBO> boList = new ArrayList<>(doList.size());
        for (IntentDefDO d : doList) {
            boList.add(convertToBo(d));
        }
        return new PageData<>(boList, count);
    }

    public List<IntentDefBO> selectByAgentId(TenantId tenantId, String agentId) {
        requireTenant(tenantId);
        QueryWrapper qw = new QueryWrapper();
        qw.eq(IntentDefDO::getTenantId, tenantId.value())
                .eq(IntentDefDO::getDelFlag, 0)
                .eq(IntentDefDO::getEnabled, "1")
                .eq(IntentDefDO::getStatus, 1)
                .and("(agent_id = ? OR agent_id = 'default')", agentId)
                .orderBy(IntentDefDO::getPriority, true);
        List<IntentDefDO> doList = intentDefMapper.selectListByQuery(qw);
        List<IntentDefBO> boList = new ArrayList<>(doList.size());
        for (IntentDefDO d : doList) {
            boList.add(convertToBo(d));
        }
        return boList;
    }

    public List<IntentDefBO> selectByCategory(TenantId tenantId, String agentId, String category) {
        requireTenant(tenantId);
        QueryWrapper qw = new QueryWrapper();
        qw.eq(IntentDefDO::getTenantId, tenantId.value())
                .eq(IntentDefDO::getDelFlag, 0)
                .eq(IntentDefDO::getEnabled, "1")
                .eq(IntentDefDO::getStatus, 1)
                .eq(IntentDefDO::getCategory, category)
                .and("(agent_id = ? OR agent_id = 'default')", agentId)
                .orderBy(IntentDefDO::getPriority, true);
        List<IntentDefDO> doList = intentDefMapper.selectListByQuery(qw);
        List<IntentDefBO> boList = new ArrayList<>(doList.size());
        for (IntentDefDO d : doList) {
            boList.add(convertToBo(d));
        }
        return boList;
    }

    public IntentDefBO selectById(TenantId tenantId, Long id) {
        requireTenant(tenantId);
        IntentDefDO intentDO =
                intentDefMapper.selectOneByQuery(
                        QueryWrapper.create()
                                .eq(IntentDefDO::getTenantId, tenantId.value())
                                .eq(IntentDefDO::getId, id));
        if (intentDO == null) return null;
        return convertToBo(intentDO);
    }

    public IntentDefBO create(TenantId tenantId, IntentDefBO bo) {
        requireTenant(tenantId);
        if (bo == null) throw new IllegalArgumentException("intent definition must not be null");
        bo.setTenantId(tenantId.value());
        IntentDefDO intentDO = new IntentDefDO();
        copyToDo(bo, intentDO);
        if (intentDO.getStatus() == null) intentDO.setStatus(1);
        intentDO.setDelFlag(0);
        intentDefMapper.insertSelective(intentDO);
        bo.setId(intentDO.getId());
        return bo;
    }

    public IntentDefBO update(TenantId tenantId, IntentDefBO bo) {
        requireTenant(tenantId);
        if (bo == null || bo.getId() == null)
            throw new IllegalArgumentException("intent definition and id are required");
        bo.setTenantId(tenantId.value());
        IntentDefDO intentDO = new IntentDefDO();
        copyToDo(bo, intentDO);
        intentDO.setId(bo.getId());
        intentDO.setDelFlag(null);
        intentDefMapper.updateByQuery(
                intentDO,
                QueryWrapper.create()
                        .eq(IntentDefDO::getTenantId, tenantId.value())
                        .eq(IntentDefDO::getId, bo.getId())
                        .eq(IntentDefDO::getDelFlag, 0));
        return bo;
    }

    public void deleteById(TenantId tenantId, Long id) {
        requireTenant(tenantId);
        intentDefMapper.deleteByQuery(
                QueryWrapper.create()
                        .eq(IntentDefDO::getTenantId, tenantId.value())
                        .eq(IntentDefDO::getId, id));
    }

    public void deleteByIds(TenantId tenantId, List<Long> ids) {
        requireTenant(tenantId);
        for (Long id : ids) {
            deleteById(tenantId, id);
        }
    }

    /** 获取所有启用意图定义选项（下拉选择用） */
    public List<IdNameOptionVO> selectAllOptions(TenantId tenantId) {
        requireTenant(tenantId);
        QueryWrapper qw = new QueryWrapper();
        qw.eq(IntentDefDO::getTenantId, tenantId.value())
                .eq(IntentDefDO::getDelFlag, 0)
                .eq(IntentDefDO::getEnabled, "1")
                .eq(IntentDefDO::getStatus, 1)
                .orderBy(IntentDefDO::getPriority, true);
        List<IntentDefDO> doList = intentDefMapper.selectListByQuery(qw);
        return doList.stream()
                .map(
                        d ->
                                IdNameOptionVO.builder()
                                        .id(d.getId())
                                        .name(d.getName())
                                        .code(d.getCode())
                                        .build())
                .collect(java.util.stream.Collectors.toList());
    }

    private IntentDefBO convertToBo(IntentDefDO d) {
        IntentDefBO bo = new IntentDefBO();
        bo.setId(d.getId());
        bo.setAgentId(d.getAgentId());
        bo.setCode(d.getCode());
        bo.setName(d.getName());
        bo.setDescription(d.getDescription());
        bo.setCategory(d.getCategory());
        bo.setPriority(d.getPriority());
        bo.setConfidenceThreshold(d.getConfidenceThreshold());
        bo.setTargetNode(d.getTargetNode());
        bo.setStatus(d.getStatus());
        bo.setDelFlag(d.getDelFlag());
        bo.setCreateBy(d.getCreateBy());
        bo.setCreateTime(d.getCreateTime());
        bo.setUpdateBy(d.getUpdateBy());
        bo.setUpdateTime(d.getUpdateTime());
        if (d.getExamples() != null) {
            bo.setExamples(JSONUtil.toList(d.getExamples(), String.class));
        }
        if (d.getRequireSlotFilling() != null) {
            bo.setRequireSlotFilling("1".equals(d.getRequireSlotFilling()));
        }
        if (d.getEnabled() != null) {
            bo.setEnabled("1".equals(d.getEnabled()));
        }
        if (d.getSlots() != null) {
            bo.setSlots(JSONUtil.toBean(d.getSlots(), Map.class, true));
        }
        if (d.getParameterMapping() != null) {
            bo.setParameterMapping(JSONUtil.toBean(d.getParameterMapping(), Map.class, true));
        }
        if (d.getSlotDefaults() != null) {
            bo.setSlotDefaults(JSONUtil.toBean(d.getSlotDefaults(), Map.class, true));
        }
        return bo;
    }

    private void copyToDo(IntentDefBO bo, IntentDefDO d) {
        d.setTenantId(bo.getTenantId());
        d.setAgentId(bo.getAgentId());
        d.setCode(bo.getCode());
        d.setName(bo.getName());
        d.setDescription(bo.getDescription());
        d.setCategory(bo.getCategory());
        d.setPriority(bo.getPriority());
        d.setConfidenceThreshold(bo.getConfidenceThreshold());
        d.setExamples(bo.getExamples() != null ? JSONUtil.toJsonStr(bo.getExamples()) : null);
        d.setTargetNode(bo.getTargetNode());
        d.setRequireSlotFilling(Boolean.TRUE.equals(bo.getRequireSlotFilling()) ? "1" : "0");
        d.setSlots(bo.getSlots() != null ? JSONUtil.toJsonStr(bo.getSlots()) : null);
        d.setParameterMapping(
                bo.getParameterMapping() != null
                        ? JSONUtil.toJsonStr(bo.getParameterMapping())
                        : null);
        d.setSlotDefaults(
                bo.getSlotDefaults() != null ? JSONUtil.toJsonStr(bo.getSlotDefaults()) : null);
        d.setEnabled(Boolean.TRUE.equals(bo.getEnabled()) ? "1" : "0");
        d.setStatus(bo.getStatus());
        d.setDelFlag(bo.getDelFlag());
    }

    private static void requireTenant(TenantId tenantId) {
        TenantScope.requireMatches(tenantId);
    }
}
