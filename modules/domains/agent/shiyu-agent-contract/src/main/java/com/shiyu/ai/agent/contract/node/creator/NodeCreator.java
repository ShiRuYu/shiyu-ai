package com.shiyu.ai.agent.contract.node.creator;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;

/**
 * 单种节点类型的创建器：节点工厂收集全部创建器 Bean 后按 {@link #getType()}
 * 建索引（同类型先注册者胜出），建图时按节点配置的类型分发到对应创建器。
 */
public interface NodeCreator {
    /**
     * 本创建器负责的节点类型，作为工厂分发的键。
     *
     * @return 节点类型
     */
    NodeType getType();

    /**
     * 按配置创建节点实例，并注入该类型所需的依赖（如模型引擎、检索服务）。
     *
     * @param config 节点配置，实际类型通常为该节点的配置子类
     * @return 尚未绑定执行历史与重试策略的节点实例，由工厂随后装配
     */
    BaseNode create(NodeConfig config);
}
