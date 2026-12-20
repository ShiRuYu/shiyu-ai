package com.shiyu.ai.agent.implementation.node.creator;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.memory.ShortTermMemoryConfig;
import com.shiyu.ai.agent.implementation.node.memory.ShortTermMemoryNode;
import com.shiyu.ai.agent.implementation.runtime.model.AgentExecutionContext;

import org.springframework.stereotype.Component;

/**
 * 短期记忆节点（{@link NodeType#MEMORY_SHORT_TERM}）的工厂：把图配置与注入的
 * Agent 执行上下文组装成 {@link ShortTermMemoryNode}，供节点注册表按类型创建实例。
 */
@Component
public class ShortTermMemoryNodeCreator implements NodeCreator {
    /** Agent 执行上下文，创建节点时透传给 ShortTermMemoryNode 读写会话内短期记忆。 */
    private final AgentExecutionContext memoryService;

    /**
     * 注入 Agent 执行上下文。
     *
     * @param memoryService 执行上下文，节点执行时用它存取当前会话的短期记忆
     */
    public ShortTermMemoryNodeCreator(AgentExecutionContext memoryService) {
        this.memoryService = memoryService;
    }

    /**
     * 返回本工厂负责的节点类型。
     *
     * @return 恒为 {@link NodeType#MEMORY_SHORT_TERM}
     */
    @Override
    public NodeType getType() {
        return NodeType.MEMORY_SHORT_TERM;
    }

    /**
     * 将通用配置强转为 {@link ShortTermMemoryConfig}，连同执行上下文构建节点；
     * 配置类型不符时抛 {@link ClassCastException}。
     *
     * @param config 图中该节点的配置，须为 ShortTermMemoryConfig
     * @return 新建的 ShortTermMemoryNode
     */
    @Override
    public BaseNode create(NodeConfig config) {
        return ShortTermMemoryNode.builder()
                .config((ShortTermMemoryConfig) config)
                .memoryService(memoryService)
                .build();
    }
}
