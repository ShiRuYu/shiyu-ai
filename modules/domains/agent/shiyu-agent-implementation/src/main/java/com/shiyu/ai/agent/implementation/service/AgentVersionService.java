package com.shiyu.ai.agent.implementation.service;

import com.shiyu.ai.agent.implementation.request.VersionRequest;
import com.shiyu.ai.agent.implementation.vo.AgentVersionDetailVO;
import com.shiyu.ai.agent.implementation.vo.AgentVersionVO;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * Agent 版本生命周期服务：版本查询、创建、更新、删除、发布、归档、激活与复制。
 *
 * <p>图配置与画布编辑见 {@link AgentGraphEditService}。
 */
public interface AgentVersionService {

    // ========== 版本基础 CRUD ==========

    /**
     * 查询 智能体 Version 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    List<AgentVersionVO> getVersions(ActorContext actor, String agentId);

    /**
     * 查询 智能体 Version 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @param versionId 用于定位version的标识。
     * @return 返回 智能体 Version 相关操作生成的结果数据。
     */
    AgentVersionDetailVO getVersionDetail(ActorContext actor, String agentId, Long versionId);

    /**
     * 创建或保存 智能体 Version 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @param request 封装本次操作所需业务字段的请求对象。
     * @return 返回 智能体 Version 相关操作生成的结果数据。
     */
    AgentVersionVO createVersion(ActorContext actor, String agentId, VersionRequest request);

    /**
     * 更新或设置 智能体 Version 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @param versionId 用于定位version的标识。
     * @param request 封装本次操作所需业务字段的请求对象。
     * @return 返回 智能体 Version 相关操作生成的结果数据。
     */
    AgentVersionVO updateVersion(
            ActorContext actor, String agentId, Long versionId, VersionRequest request);

    /**
     * 删除或移除 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @param versionId 用于定位version的标识。
     */
    void deleteVersion(ActorContext actor, String agentId, Long versionId);

    // ========== 版本生命周期 ==========

    /**
     * 发布或发送 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @param versionId 用于定位version的标识。
     */
    void publishVersion(ActorContext actor, String agentId, Long versionId);

    /**
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @param versionId 用于定位version的标识。
     */
    void archiveVersion(ActorContext actor, String agentId, Long versionId);

    /**
     * 执行 智能体 Version 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @param versionId 用于定位version的标识。
     */
    void activateVersion(ActorContext actor, String agentId, Long versionId);

    /**
     * 执行 智能体 Version 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param agentId 用于定位agent的标识。
     * @param request 封装本次操作所需业务字段的请求对象。
     * @return 返回 智能体 Version 相关操作生成的结果数据。
     */
    AgentVersionVO copyVersion(ActorContext actor, String agentId, VersionRequest request);
}
