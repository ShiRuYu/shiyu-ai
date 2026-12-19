package com.shiyu.ai.agent.implementation.node.creator;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.condition.ConditionConfig;
import com.shiyu.ai.agent.implementation.node.condition.ConditionNode;

import org.springframework.stereotype.Component;

/**
 * 条件节点创建器：无外部依赖，按条件配置直接构建分支判定节点。
 */
@Component
public class ConditionNodeCreator implements NodeCreator {

    /**
     * 返回本创建器负责的节点类型。
     *
     * @return 条件节点类型
     */
    @Override
    public NodeType getType() {
        return NodeType.CONDITION;
    }

    /**
     * 按配置创建条件节点实例。
     *
     * @param config 节点配置，创建前已由工厂转换为本类型配置类
     * @return 条件节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        return ConditionNode.builder().config((ConditionConfig) config).build();
    }
}
