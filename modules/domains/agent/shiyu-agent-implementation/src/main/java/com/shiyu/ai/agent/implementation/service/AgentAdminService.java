package com.shiyu.ai.agent.implementation.service;

import com.shiyu.ai.agent.implementation.request.AgentRequest;
import com.shiyu.ai.agent.implementation.vo.AgentDetailVO;
import com.shiyu.ai.agent.implementation.vo.AgentVO;
import com.shiyu.ai.agent.implementation.vo.NodeTypeMetaVO;
import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.vo.IdNameOptionVO;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;

/**
 * Agent 管理端服务：租户内 Agent 定义的分页与详情查询、创建、修改、删除，
 * 以及画布节点类型元数据和启用中 Agent 的下拉选项。写操作在事务内落库后失效该 Agent 的运行时缓存。
 */
public interface AgentAdminService {

    /**
     * 按名称模糊匹配与状态精确匹配，分页列出当前租户未删除的 Agent 定义。
     *
     * @param actor 调用方上下文，取其租户限定查询范围
     * @param pageNo 页码，从 1 开始；与 pageSize 任一为空时不分页
     * @param pageSize 每页条数
     * @param name Agent 名称模糊筛选，空白时不限
     * @param status Agent 状态码精确筛选，为空时不限
     * @return total 为符合条件的总数，items 为当前页 Agent 列表项
     */
    PageData<AgentVO> getPage(
            ActorContext actor, Number pageNo, Number pageSize, String name, Integer status);

    /**
     * 按主键读取当前租户的 Agent 详情，并附带其全部版本列表与解析后的 extInfo。
     *
     * @param actor 调用方上下文，取其租户限定查询范围
     * @param id Agent 定义主键
     * @return Agent 详情；该租户下不存在或已删除时为 null
     */
    AgentDetailVO getById(ActorContext actor, Long id);

    /**
     * 在当前租户新建 Agent 定义：agentId 已被占用时抛错，status 未给时默认 1（启用）。
     * 事务提交路径上失效该 agentId 在本租户的运行时缓存，避免读到旧定义。
     *
     * @param actor 调用方上下文，取其租户作为新定义的归属
     * @param request agentId、名称、描述与可选状态
     * @return 落库后的 Agent 列表项（含生成的主键与当前版本）
     */
    AgentVO create(ActorContext actor, AgentRequest request);

    /**
     * 修改 Agent 的名称、描述与状态，仅覆盖 request 中非空字段，agentId 与当前版本不变；
     * 不存在时抛错。落库后失效本租户该 Agent 的运行时缓存。
     *
     * @param actor 调用方上下文，取其租户限定修改范围
     * @param id Agent 定义主键
     * @param request 待覆盖的名称、描述与状态，空字段保留原值
     * @return 修改后的 Agent 列表项
     */
    AgentVO update(ActorContext actor, Long id, AgentRequest request);

    /**
     * 软删除当前租户的 Agent 定义并失效其运行时缓存；不存在时静默返回，不抛错。
     *
     * @param actor 调用方上下文，取其租户限定删除范围
     * @param id Agent 定义主键
     */
    void deleteById(ActorContext actor, Long id);

    /**
     * 列出画布可用的全部节点类型元数据：编码、名称、说明、图标、颜色与字段定义，
     * 图标按编码小写并把下划线换成连字符生成，与租户无关。
     *
     * @return 每个 NodeType 一条元数据，顺序同枚举声明顺序
     */
    List<NodeTypeMetaVO> getNodeTypes();

    /**
     * 列出当前租户启用中（status=1、未删除）的 Agent 下拉选项，按名称升序。
     *
     * @param actor 调用方上下文，取其租户限定查询范围
     * @return 选项列表，id 为主键、name 为名称、code 为 agentId
     */
    List<IdNameOptionVO> listAllOptions(ActorContext actor);
}
