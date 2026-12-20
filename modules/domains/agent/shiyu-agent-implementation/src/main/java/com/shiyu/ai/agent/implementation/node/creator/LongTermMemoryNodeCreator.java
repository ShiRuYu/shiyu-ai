package com.shiyu.ai.agent.implementation.node.creator;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.memory.LongTermMemoryConfig;
import com.shiyu.ai.agent.implementation.node.memory.LongTermMemoryNode;
import com.shiyu.ai.memory.contract.api.MemoryIngestionPort;

import org.springframework.stereotype.Component;

/**
 * 长期记忆节点创建器：把长期记忆写入端口注入每个新建节点，节点类型为 MEMORY_LONG_TERM。
 */
@Component
public class LongTermMemoryNodeCreator implements NodeCreator {
    /**
     * 注入每个新建节点的长期记忆写入端口。
     */
    private final MemoryIngestionPort memoryService;

    /**
     * 创建长期记忆节点创建器。
     *
     * @param memoryService 长期记忆写入端口，构造注入后传给每个新建节点
     */
    public LongTermMemoryNodeCreator(MemoryIngestionPort memoryService) {
        this.memoryService = memoryService;
    }

    /**
     * 返回本创建器负责的节点类型。
     *
     * @return MEMORY_LONG_TERM
     */
    @Override
    public NodeType getType() {
        return NodeType.MEMORY_LONG_TERM;
    }

    /**
     * 按配置创建长期记忆节点实例并注入长期记忆写入端口。
     *
     * @param config 节点配置，创建前已由工厂转换为本类型配置类
     * @return 长期记忆节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        return LongTermMemoryNode.builder()
                .config((LongTermMemoryConfig) config)
                .memoryService(memoryService)
                .build();
    }
}
