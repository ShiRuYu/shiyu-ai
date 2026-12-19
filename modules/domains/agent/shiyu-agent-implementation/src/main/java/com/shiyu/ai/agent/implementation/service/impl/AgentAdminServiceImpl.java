package com.shiyu.ai.agent.implementation.service.impl;

import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.implementation.node.NodeTypeRegistry;
import com.shiyu.ai.agent.implementation.domain.model.AgentDefBO;
import com.shiyu.ai.agent.implementation.domain.model.AgentVersionBO;
import com.shiyu.ai.agent.implementation.port.repository.AgentAdminRepository;
import com.shiyu.ai.agent.implementation.request.AgentRequest;
import com.shiyu.ai.agent.implementation.service.AgentAdminService;
import com.shiyu.ai.agent.implementation.service.AgentService;
import com.shiyu.ai.agent.implementation.vo.AgentDetailVO;
import com.shiyu.ai.agent.implementation.vo.AgentVO;
import com.shiyu.ai.agent.implementation.vo.AgentVersionVO;
import com.shiyu.ai.agent.implementation.vo.NodeTypeMetaVO;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.extern.slf4j.Slf4j;

import org.apache.commons.lang3.tuple.Pair;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.type.TypeReference;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 提供 智能体 Admin 的查询、创建、更新及调用服务，协调业务变更和领域协作。
 */
@Slf4j
@Service
public class AgentAdminServiceImpl implements AgentAdminService {

    /**
     * agentAdminRepository 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final AgentAdminRepository agentAdminRepository;
    /**
     * agentService 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final AgentService agentService;

    /**
     * 执行 智能体 Admin 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param agentAdminRepository 用于完成本次业务处理的 agentAdminRepository 参数。
     * @param agentService 用于完成本次业务处理的 agentService 参数。
     */
    public AgentAdminServiceImpl(
            AgentAdminRepository agentAdminRepository, AgentService agentService) {
        this.agentAdminRepository = agentAdminRepository;
        this.agentService = agentService;
    }

    /**
     * 查询 智能体 Admin 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param pageNo 分页页码，从 1 开始。
     * @param pageSize 每页返回的数据数量。
     * @param name 用于定位或筛选目标业务对象的业务值。
     * @param status 用于完成本次业务处理的 status 参数。
     * @return 返回总数及当前页数据，左值为总数，右值为数据列表。
     */
    @Override
    public Pair<Long, List<AgentVO>> getPage(
            ActorContext actor, Number pageNo, Number pageSize, String name, Integer status) {
        Pair<Long, List<AgentDefBO>> result =
                agentAdminRepository.selectPage(actor.tenantId(), pageNo, pageSize, name, status);
        List<AgentVO> vos = result.getRight().stream().map(this::toVO).collect(Collectors.toList());
        return Pair.of(result.getLeft(), vos);
    }

    /**
     * 查询 智能体 Admin 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param id 用于定位目标业务对象的标识。
     * @return 返回 智能体 Admin 相关操作生成的结果数据。
     */
    @Override
    public AgentDetailVO getById(ActorContext actor, Long id) {
        AgentDefBO def = agentAdminRepository.selectById(actor.tenantId(), id);
        if (def == null) return null;
        List<AgentVersionBO> versions =
                agentAdminRepository.selectVersionsByAgentId(actor.tenantId(), def.getAgentId());
        List<AgentVersionVO> versionVOs =
                versions.stream().map(this::toVersionVO).collect(Collectors.toList());
        return AgentDetailVO.builder()
                .id(def.getId())
                .agentId(def.getAgentId())
                .name(def.getName())
                .description(def.getDescription())
                .currentVersion(def.getCurrentVersion())
                .status(def.getStatus())
                .extInfo(parseExtInfo(def.getExtInfo()))
                .versions(versionVOs)
                .createTime(def.getCreateTime())
                .updateTime(def.getUpdateTime())
                .build();
    }

    /**
     * 执行 智能体 Admin 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public AgentVO create(ActorContext actor, AgentRequest request) {
        AgentDefBO existing =
                agentAdminRepository.selectByAgentId(actor.tenantId(), request.getAgentId());
        if (existing != null) {
            throw new IllegalArgumentException("Agent标识已存在: " + request.getAgentId());
        }
        AgentDefBO def = new AgentDefBO();
        def.setAgentId(request.getAgentId());
        def.setName(request.getName());
        def.setDescription(request.getDescription());
        def.setStatus(request.getStatus() != null ? request.getStatus() : 1);
        agentAdminRepository.create(actor.tenantId(), def);
        evictAgentCache(actor, def.getAgentId());
        return toVO(def);
    }

    /**
     * 执行 智能体 Admin 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public AgentVO update(ActorContext actor, Long id, AgentRequest request) {
        AgentDefBO def = agentAdminRepository.selectById(actor.tenantId(), id);
        if (def == null) throw new IllegalArgumentException("Agent不存在: " + id);
        if (request.getName() != null) def.setName(request.getName());
        if (request.getDescription() != null) def.setDescription(request.getDescription());
        if (request.getStatus() != null) def.setStatus(request.getStatus());
        def.setUpdateTime(LocalDateTime.now());
        agentAdminRepository.update(actor.tenantId(), def);
        evictAgentCache(actor, def.getAgentId());
        return toVO(def);
    }

    /**
     * 执行 智能体 Admin 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(ActorContext actor, Long id) {
        AgentDefBO def = agentAdminRepository.selectById(actor.tenantId(), id);
        if (def == null) return;
        agentAdminRepository.deleteById(actor.tenantId(), id);
        evictAgentCache(actor, def.getAgentId());
    }

    /**
     * 查询 智能体 Admin 相关业务数据，并返回处理结果。
     *
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    @Override
    public List<NodeTypeMetaVO> getNodeTypes() {
        List<NodeTypeMetaVO> metas = new ArrayList<>();
        for (NodeType type : NodeType.values()) {
            metas.add(
                    NodeTypeMetaVO.builder()
                            .code(type.getCode())
                            .name(type.getName())
                            .description(type.getDescription())
                            .icon("icon-" + type.getCode().toLowerCase().replace("_", "-"))
                            .color(NodeTypeRegistry.color(type))
                            .fields(NodeTypeRegistry.fieldMetas(type))
                            .build());
        }
        return metas;
    }

    /**
     * 查询 智能体 Admin 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    @Override
    public List<IdNameOptionVO> listAllOptions(ActorContext actor) {
        List<AgentDefBO> list = agentAdminRepository.selectAllActive(actor.tenantId());
        return list.stream()
                .map(
                        d ->
                                IdNameOptionVO.builder()
                                        .id(d.getId())
                                        .name(d.getName())
                                        .code(d.getAgentId())
                                        .build())
                .collect(Collectors.toList());
    }


    private void evictAgentCache(ActorContext actor, String agentId) {
        agentService.evictRuntimeCache(actor, agentId);
    }

    private AgentVO toVO(AgentDefBO def) {
        return AgentVO.builder()
                .id(def.getId())
                .agentId(def.getAgentId())
                .name(def.getName())
                .description(def.getDescription())
                .currentVersion(def.getCurrentVersion())
                .status(def.getStatus())
                .extInfo(parseExtInfo(def.getExtInfo()))
                .createTime(def.getCreateTime())
                .updateTime(def.getUpdateTime())
                .build();
    }

    private Map<String, Object> parseExtInfo(String extInfo) {
        if (extInfo == null || extInfo.isBlank()) return null;
        return JSONUtils.parseObject(extInfo, new TypeReference<Map<String, Object>>() {});
    }

    private AgentVersionVO toVersionVO(AgentVersionBO v) {
        return AgentVersionVO.builder()
                .id(v.getId())
                .agentId(v.getAgentId())
                .versionNumber(v.getVersionNumber())
                .description(v.getDescription())
                .status(v.getStatus())
                .createTime(v.getCreateTime())
                .updateTime(v.getUpdateTime())
                .build();
    }
}
