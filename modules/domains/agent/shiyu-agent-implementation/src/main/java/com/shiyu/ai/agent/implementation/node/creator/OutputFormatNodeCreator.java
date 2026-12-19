package com.shiyu.ai.agent.implementation.node.creator;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.output.OutputFormatConfig;
import com.shiyu.ai.agent.implementation.node.output.OutputFormatNode;

import org.springframework.stereotype.Component;

/**
 * 输出格式化节点创建器：无外部依赖，按输出配置直接构建格式化节点。
 */
@Component
public class OutputFormatNodeCreator implements NodeCreator {

    /**
     * 返回本创建器负责的节点类型。
     *
     * @return 输出格式化节点类型
     */
    @Override
    public NodeType getType() {
        return NodeType.OUTPUT_FORMAT;
    }

    /**
     * 按配置创建输出格式化节点实例。
     *
     * @param config 节点配置，创建前已由工厂转换为本类型配置类
     * @return 输出格式化节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        return OutputFormatNode.builder().config((OutputFormatConfig) config).build();
    }
}
