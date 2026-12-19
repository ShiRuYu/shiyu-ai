package com.shiyu.ai.agent.implementation.node.creator;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.transform.TransformConfig;
import com.shiyu.ai.agent.implementation.node.transform.TransformNode;

import org.springframework.stereotype.Component;

/**
 * 转换节点创建器：无外部依赖，按转换配置直接构建数据格式转换节点。
 */
@Component
public class TransformNodeCreator implements NodeCreator {

    /**
     * 返回本创建器负责的节点类型。
     *
     * @return 转换节点类型
     */
    @Override
    public NodeType getType() {
        return NodeType.TRANSFORM;
    }

    /**
     * 按配置创建转换节点实例。
     *
     * @param config 节点配置，创建前已由工厂转换为本类型配置类
     * @return 转换节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        return TransformNode.builder().config((TransformConfig) config).build();
    }
}
