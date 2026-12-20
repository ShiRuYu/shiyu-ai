package com.shiyu.ai.agent.implementation.node.creator;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.llm.LlmCallConfig;
import com.shiyu.ai.agent.implementation.node.llm.LlmCallNode;
import com.shiyu.ai.model.contract.api.ChatEngine;

import org.springframework.stereotype.Component;

/**
 * LLM 调用节点创建器：把大模型对话引擎注入每个新建节点，节点类型为 LLM_CALL。
 */
@Component
public class LlmCallNodeCreator implements NodeCreator {
    /**
     * 注入每个新建节点的大模型对话引擎。
     */
    private final ChatEngine chatEngine;

    /**
     * 创建 LLM 调用节点创建器。
     *
     * @param chatEngine 大模型对话引擎，构造注入后传给每个新建节点
     */
    public LlmCallNodeCreator(ChatEngine chatEngine) {
        this.chatEngine = chatEngine;
    }

    /**
     * 返回本创建器负责的节点类型。
     *
     * @return LLM_CALL
     */
    @Override
    public NodeType getType() {
        return NodeType.LLM_CALL;
    }

    /**
     * 按配置创建LLM 调用节点实例并注入大模型对话引擎。
     *
     * @param config 节点配置，创建前已由工厂转换为本类型配置类
     * @return LLM 调用节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        return LlmCallNode.builder().config((LlmCallConfig) config).chatEngine(chatEngine).build();
    }
}
