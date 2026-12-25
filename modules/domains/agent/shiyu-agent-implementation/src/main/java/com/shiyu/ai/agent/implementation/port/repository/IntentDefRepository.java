package com.shiyu.ai.agent.implementation.port.repository;

import com.shiyu.ai.agent.implementation.domain.model.IntentDefBO;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 意图定义的持久化端口：管理端分页维护，运行时按 Agent 与类别加载启用意图；
 * 删除为物理删除，新增与更新时状态重置为启用。
 */
public interface IntentDefRepository {
    /**
     * 分页查询未删除的意图定义，按优先级升序。
     *
     * @param tenantId 意图所属租户
     * @param pageNo 页码，从 1 开始；与 pageSize 任一为 null 时不分页
     * @param pageSize 每页条数
     * @param agentId Agent 精确筛选，为 null 时不筛选
     * @param name 名称模糊匹配关键字，为 null 时不筛选
     * @param code 编码模糊匹配关键字，为 null 时不筛选
     * @param category 类别精确筛选，为 null 时不筛选
     * @return total 为符合条件的总数，items 为当前页意图
     */
    PageData<IntentDefBO> selectPage(
            TenantId tenantId,
            Number pageNo,
            Number pageSize,
            String agentId,
            String name,
            String code,
            String category);

    /**
     * 加载某 Agent 运行时可用的意图：启用且未删除，
     * 含 agent_id 为 default 的通用意图，按优先级升序。
     *
     * @param tenantId 意图所属租户
     * @param agentId Agent 业务标识
     * @return 意图列表；无记录时为空列表
     */
    List<IntentDefBO> selectByAgentId(TenantId tenantId, String agentId);

    /**
     * 加载某 Agent 指定类别下运行时可用的意图，口径同 selectByAgentId。
     *
     * @param tenantId 意图所属租户
     * @param agentId Agent 业务标识
     * @param category 意图类别
     * @return 按优先级升序排列的意图列表；无记录时为空列表
     */
    List<IntentDefBO> selectByCategory(TenantId tenantId, String agentId, String category);

    /**
     * 按主键查询意图定义。
     *
     * @param tenantId 意图所属租户
     * @param id 意图主键
     * @return 意图定义；不存在时为 null
     */
    IntentDefBO selectById(TenantId tenantId, Long id);

    /**
     * 新增意图定义并回填生成的主键；落库时状态置为启用、删除标记清零。
     *
     * @param tenantId 意图所属租户，以此参数为准
     * @param bo 待新增的意图定义
     * @return 回填主键后的同一对象
     */
    IntentDefBO create(TenantId tenantId, IntentDefBO bo);

    /**
     * 按主键更新意图定义（限定租户）；状态与删除标记重置为启用、未删除。
     *
     * @param tenantId 意图所属租户，以此参数为准
     * @param bo 待更新的意图定义，主键不能为空
     * @return 传入对象
     */
    IntentDefBO update(TenantId tenantId, IntentDefBO bo);

    /**
     * 按主键物理删除意图定义（限定租户）。
     *
     * @param tenantId 意图所属租户
     * @param id 意图主键
     */
    void deleteById(TenantId tenantId, Long id);

    /**
     * 按主键批量物理删除意图定义，逐条执行 deleteById。
     *
     * @param tenantId 意图所属租户
     * @param ids 意图主键集合
     */
    void deleteByIds(TenantId tenantId, List<Long> ids);

    /**
     * 查询全部启用且未删除意图的下拉选项，按优先级升序。
     *
     * @param tenantId 意图所属租户
     * @return 含主键、名称与编码的选项列表；无记录时为空列表
     */
    List<IdNameOptionVO> selectAllOptions(TenantId tenantId);
}
