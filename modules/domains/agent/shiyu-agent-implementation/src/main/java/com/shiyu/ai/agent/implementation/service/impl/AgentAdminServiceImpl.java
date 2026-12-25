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
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.type.TypeReference;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * AgentAdminService 实现：经仓储读写租户内 Agent 定义，详情附带版本列表，
 * 创建、修改、删除在事务内完成并失效本租户该 Agent 的运行时缓存。
 */
@Slf4j
@Service
public class AgentAdminServiceImpl implements AgentAdminService {

    /**
     * Agent 定义与版本仓储，全部查询带租户与未删除条件。
     */
    private final AgentAdminRepository agentAdminRepository;
    /**
     * Agent 运行时服务，定义变更后经它失效缓存。
     */
    private final AgentService agentService;

    /**
     * 注入仓储与运行时服务。
     *
     * @param agentAdminRepository Agent 定义与版本仓储
     * @param agentService Agent 运行时服务，用于失效缓存
     */
    public AgentAdminServiceImpl(
            AgentAdminRepository agentAdminRepository, AgentService agentService) {
        this.agentAdminRepository = agentAdminRepository;
        this.agentService = agentService;
    }

    /**
     * 按名称模糊匹配与状态精确匹配，分页列出当前租户未删除的 Agent 定义并转列表项。
     *
     * @param actor 调用方上下文，取其租户限定查询范围
     * @param pageNo 页码，从 1 开始；与 pageSize 任一为空时不分页
     * @param pageSize 每页条数
     * @param name Agent 名称模糊筛选，空白时不限
     * @param status Agent 状态码精确筛选，为空时不限
     * @return total 为符合条件的总数，items 为当前页 Agent 列表项
     */
    @Override
    public PageData<AgentVO> getPage(
            ActorContext actor, Number pageNo, Number pageSize, String name, Integer status) {
        PageData<AgentDefBO> result =
                agentAdminRepository.selectPage(
                        actor.tenantId(),
                        PageQuery.normalizePageNumOrNull(pageNo),
                        PageQuery.normalizePageSizeOrNull(pageSize),
                        name,
                        status);
        List<AgentVO> vos = result.getItems().stream().map(this::toVO).collect(Collectors.toList());
        return new PageData<>(vos, result.getTotal());
    }

    /**
     * 按主键读取 Agent 详情：定义不存在返回 null；存在时附带全部版本列表，extInfo 解析为 Map。
     *
     * @param actor 调用方上下文，取其租户限定查询范围
     * @param id Agent 定义主键
     * @return Agent 详情，不存在或已删除时为 null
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
     * 新建 Agent 定义：同租户 agentId 已存在时抛错，status 未给时默认 1（启用）；
     * 事务内落库后失效本租户该 agentId 的运行时缓存。
     *
     * @param actor 调用方上下文，取其租户作为新定义的归属
     * @param request agentId、名称、描述与可选状态
     * @return 落库后的 Agent 列表项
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
     * 修改 Agent 名称、描述与状态，仅覆盖 request 非空字段并刷新更新时间；不存在时抛错。
     * 事务内落库后失效本租户该 Agent 的运行时缓存。
     *
     * @param actor 调用方上下文，取其租户限定修改范围
     * @param id Agent 定义主键
     * @param request 待覆盖的名称、描述与状态，空字段保留原值
     * @return 修改后的 Agent 列表项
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
     * 软删除 Agent 定义并失效运行时缓存；不存在时静默返回。事务内完成。
     *
     * @param actor 调用方上下文，取其租户限定删除范围
     * @param id Agent 定义主键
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
     * 枚举全部 NodeType 组装画布节点元数据：图标由编码小写加连字符化生成，颜色与字段定义取自节点类型注册表。
     *
     * @return 每个节点类型一条元数据，顺序同枚举声明顺序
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
     * 列出当前租户启用中（status=1、未删除）的 Agent 选项，按名称升序，code 取 agentId。
     *
     * @param actor 调用方上下文，取其租户限定查询范围
     * @return 下拉选项列表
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
