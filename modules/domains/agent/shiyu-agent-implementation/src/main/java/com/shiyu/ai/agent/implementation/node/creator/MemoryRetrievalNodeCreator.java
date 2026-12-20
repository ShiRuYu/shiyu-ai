package com.shiyu.ai.agent.implementation.node.creator;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.memory.MemoryRetrievalConfig;
import com.shiyu.ai.agent.implementation.node.memory.MemoryRetrievalNode;
import com.shiyu.ai.memory.contract.api.MemoryQueryPort;

import org.springframework.stereotype.Component;

/**
 * 记忆检索节点创建器：把记忆检索端口注入每个新建节点，节点类型为 MEMORY_RETRIEVAL。
 */
@Component
public class MemoryRetrievalNodeCreator implements NodeCreator {
    /**
     * 注入每个新建节点的记忆检索端口。
     */
    private final MemoryQueryPort memoryService;

    /**
     * 创建记忆检索节点创建器。
     *
     * @param memoryService 记忆检索端口，构造注入后传给每个新建节点
     */
    public MemoryRetrievalNodeCreator(MemoryQueryPort memoryService) {
        this.memoryService = memoryService;
    }

    /**
     * 返回本创建器负责的节点类型。
     *
     * @return MEMORY_RETRIEVAL
     */
    @Override
    public NodeType getType() {
        return NodeType.MEMORY_RETRIEVAL;
    }

    /**
     * 按配置创建记忆检索节点实例并注入记忆检索端口。
     *
     * @param config 节点配置，创建前已由工厂转换为本类型配置类
     * @return 记忆检索节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        return MemoryRetrievalNode.builder()
                .config((MemoryRetrievalConfig) config)
                .memoryService(memoryService)
                .build();
    }
}
