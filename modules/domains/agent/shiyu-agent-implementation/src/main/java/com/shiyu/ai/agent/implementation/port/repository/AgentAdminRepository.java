package com.shiyu.ai.agent.implementation.port.repository;

import com.shiyu.ai.agent.implementation.domain.model.AgentDefBO;
import com.shiyu.ai.agent.implementation.domain.model.AgentVersionBO;
import com.shiyu.ai.kernel.context.TenantId;

import org.apache.commons.lang3.tuple.Pair;

import java.util.List;

/**
 * Agent 定义与版本的持久化端口（管理端）：查询限定租户且排除已逻辑删除记录，
 * 删除为置删除标记，新增回填生成的主键。
 */
public interface AgentAdminRepository {
    /**
     * 分页查询未删除的 Agent 定义。
     *
     * @param tenantId 定义所属租户
     * @param pageNo 页码，从 1 开始；与 pageSize 任一为 null 时不分页
     * @param pageSize 每页条数
     * @param name 名称模糊匹配关键字，空白时不筛选
     * @param status 状态精确筛选，为 null 时不筛选
     * @return 左值为符合条件的总数，右值为当前页定义
     */
    Pair<Long, List<AgentDefBO>> selectPage(
            TenantId tenantId, Number pageNo, Number pageSize, String name, Integer status);

    /**
     * 按主键查询未删除的 Agent 定义。
     *
     * @param tenantId 定义所属租户
     * @param id 定义主键
     * @return 定义；不存在或已删除时为 null
     */
    AgentDefBO selectById(TenantId tenantId, Long id);

    /**
     * 按业务标识查询未删除的 Agent 定义。
     *
     * @param tenantId 定义所属租户
     * @param agentId Agent 业务标识
     * @return 定义；不存在或已删除时为 null
     */
    AgentDefBO selectByAgentId(TenantId tenantId, String agentId);

    /**
     * 查询租户内全部启用（status=1）且未删除的 Agent 定义，按名称升序。
     *
     * @param tenantId 定义所属租户
     * @return 启用的定义列表；无记录时为空列表
     */
    List<AgentDefBO> selectAllActive(TenantId tenantId);

    /**
     * 新增 Agent 定义并回填生成的主键与租户。
     *
     * @param tenantId 定义所属租户，以此参数为准
     * @param agentDefBO 待新增的定义
     * @return 回填主键后的同一对象
     */
    AgentDefBO create(TenantId tenantId, AgentDefBO agentDefBO);

    /**
     * 更新已存在的 Agent 定义；租户内不存在时抛 IllegalStateException。
     *
     * @param tenantId 定义所属租户
     * @param agentDefBO 待更新的定义，以其主键定位
     * @return 传入对象
     */
    AgentDefBO update(TenantId tenantId, AgentDefBO agentDefBO);

    /**
     * 按主键逻辑删除 Agent 定义（置删除标记）；不存在时无操作。
     *
     * @param tenantId 定义所属租户
     * @param id 定义主键
     */
    void deleteById(TenantId tenantId, Long id);

    /**
     * 按业务标识逻辑删除未删除的 Agent 定义；不存在时无操作。
     *
     * @param tenantId 定义所属租户
     * @param agentId Agent 业务标识
     */
    void deleteByAgentId(TenantId tenantId, String agentId);

    /**
     * 查询某 Agent 未删除的全部版本，按创建时间倒序。
     *
     * @param tenantId 版本所属租户
     * @param agentId Agent 业务标识
     * @return 版本列表；无记录时为空列表
     */
    List<AgentVersionBO> selectVersionsByAgentId(TenantId tenantId, String agentId);

    /**
     * 按主键查询未删除的 Agent 版本。
     *
     * @param tenantId 版本所属租户
     * @param versionId 版本主键
     * @return 版本；不存在或已删除时为 null
     */
    AgentVersionBO selectVersionById(TenantId tenantId, Long versionId);

    /**
     * 按 Agent 与版本号查询未删除的版本。
     *
     * @param tenantId 版本所属租户
     * @param agentId Agent 业务标识
     * @param versionNumber 版本号
     * @return 版本；不存在或已删除时为 null
     */
    AgentVersionBO selectVersionByAgentIdAndNumber(
            TenantId tenantId, String agentId, String versionNumber);

    /**
     * 新增 Agent 版本并回填生成的主键与租户。
     *
     * @param tenantId 版本所属租户，以此参数为准
     * @param versionBO 待新增的版本
     * @return 回填主键后的同一对象
     */
    AgentVersionBO createVersion(TenantId tenantId, AgentVersionBO versionBO);

    /**
     * 更新已存在的 Agent 版本；租户内不存在时抛 IllegalStateException。
     *
     * @param tenantId 版本所属租户
     * @param versionBO 待更新的版本，以其主键定位
     * @return 传入对象
     */
    AgentVersionBO updateVersion(TenantId tenantId, AgentVersionBO versionBO);

    /**
     * 按主键逻辑删除 Agent 版本（置删除标记）；不存在时无操作。
     *
     * @param tenantId 版本所属租户
     * @param versionId 版本主键
     */
    void deleteVersionById(TenantId tenantId, Long versionId);
}
