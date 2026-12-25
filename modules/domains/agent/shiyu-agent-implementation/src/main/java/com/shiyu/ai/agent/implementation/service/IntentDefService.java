package com.shiyu.ai.agent.implementation.service;

import com.shiyu.ai.agent.implementation.request.IntentDefRequest;
import com.shiyu.ai.agent.implementation.vo.IntentDefVO;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * 意图定义管理服务：租户内意图定义的分页、详情、创建、修改、删除与下拉选项。
 * 写操作后按 default Agent 重载意图定义工厂缓存；调用方租户或用户缺失时抛错。
 */
public interface IntentDefService {
    /**
     * 按所属 Agent、名称、编码与分类分页列出当前租户未删除的意图定义，按优先级升序。
     *
     * @param actor 调用方上下文，取其租户限定查询范围，租户或用户缺失时抛错
     * @param pageNo 页码，从 1 开始；与 pageSize 任一为空时不分页
     * @param pageSize 每页条数
     * @param agentId 所属 Agent 标识精确筛选，为空时不限
     * @param name 意图名称模糊筛选，为空时不限
     * @param code 意图编码模糊筛选，为空时不限
     * @param category 意图分类精确筛选，为空时不限
     * @return total 为符合条件的总数，items 为当前页意图定义
     */
    PageData<IntentDefVO> pageView(
            ActorContext actor,
            Number pageNo,
            Number pageSize,
            String agentId,
            String name,
            String code,
            String category);

    /**
     * 按主键读取当前租户的意图定义详情。
     *
     * @param actor 调用方上下文，取其租户限定查询范围
     * @param id 意图定义主键
     * @return 意图定义；不存在时为 null
     */
    IntentDefVO detailView(ActorContext actor, Long id);

    /**
     * 新建意图定义并刷新意图定义工厂缓存，使新意图立即参与识别。
     *
     * @param actor 调用方上下文，取其租户作为定义的归属
     * @param request 所属 Agent、编码、名称、描述、分类、优先级、置信阈值、目标节点与状态
     * @return 落库后的意图定义（含生成的主键）
     */
    IntentDefVO create(ActorContext actor, IntentDefRequest request);

    /**
     * 按主键覆盖更新意图定义并刷新意图定义工厂缓存。
     *
     * @param actor 调用方上下文，取其租户限定修改范围
     * @param id 意图定义主键，覆盖 request 中可能带的主键
     * @param request 更新后的意图字段
     * @return 更新后的意图定义
     */
    IntentDefVO update(ActorContext actor, Long id, IntentDefRequest request);

    /**
     * 删除单条意图定义；删除前确有该记录时刷新意图定义工厂缓存。
     *
     * @param actor 调用方上下文，取其租户限定删除范围
     * @param id 意图定义主键
     */
    void deleteById(ActorContext actor, Long id);

    /**
     * 逐条删除多条意图定义，全部删完后统一刷新一次意图定义工厂缓存。
     *
     * @param actor 调用方上下文，取其租户限定删除范围
     * @param ids 待删除的意图定义主键列表
     */
    void deleteByIds(ActorContext actor, List<Long> ids);

    /**
     * 列出当前租户意图定义的下拉选项（主键与名称）。
     *
     * @param actor 调用方上下文，取其租户限定查询范围
     * @return 意图定义选项列表
     */
    List<IdNameOptionVO> listAllOptions(ActorContext actor);
}
