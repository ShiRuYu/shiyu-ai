package com.shiyu.ai.agent.implementation.node.creator;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.DefaultNode;

import org.springframework.stereotype.Component;

/**
 * 默认节点创建器：无外部依赖，按基础配置直接构建透传节点。
 */
@Component
public class DefaultNodeCreator implements NodeCreator {

    /**
     * 返回本创建器负责的节点类型。
     *
     * @return 默认节点类型
     */
    @Override
    public NodeType getType() {
        return NodeType.DEFAULT;
    }

    /**
     * 按配置创建默认节点实例。
     *
     * @param config 节点配置，创建前已由工厂转换为本类型配置类
     * @return 默认节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        return DefaultNode.builder().config(config).build();
    }
}
