package com.shiyu.ai.agent.implementation.node.creator;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.rag.RagEnhancementConfig;
import com.shiyu.ai.agent.implementation.node.rag.RagEnhancementNode;

import org.springframework.stereotype.Component;

/**
 * RAG 增强节点创建器：无外部依赖，按增强配置直接构建检索结果增强节点。
 */
@Component
public class RagEnhancementNodeCreator implements NodeCreator {

    /**
     * 返回本创建器负责的节点类型。
     *
     * @return RAG 增强节点类型
     */
    @Override
    public NodeType getType() {
        return NodeType.RAG_ENHANCEMENT;
    }

    /**
     * 按配置创建 RAG 增强节点实例。
     *
     * @param config 节点配置，创建前已由工厂转换为本类型配置类
     * @return RAG 增强节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        return RagEnhancementNode.builder().config((RagEnhancementConfig) config).build();
    }
}
