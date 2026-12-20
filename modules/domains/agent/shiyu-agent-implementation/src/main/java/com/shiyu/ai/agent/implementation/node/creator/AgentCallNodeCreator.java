package com.shiyu.ai.agent.implementation.node.creator;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.agent.AgentCallConfig;
import com.shiyu.ai.agent.implementation.node.agent.AgentCallNode;
import com.shiyu.ai.agent.implementation.runtime.port.AgentRuntime;

import org.springframework.stereotype.Component;

/**
 * 子 Agent 调用节点创建器：把 Agent 运行时注入每个新建节点，节点类型为 AGENT_CALL。
 */
@Component
public class AgentCallNodeCreator implements NodeCreator {
    /**
     * 注入每个新建节点的 Agent 运行时。
     */
    private final AgentRuntime agentRuntime;

    /**
     * 创建子 Agent 调用节点创建器；运行时以 @Lazy 注入，避免与运行时装配形成循环依赖。
     *
     * @param agentRuntime Agent 运行时，构造注入后传给每个新建节点
     */
    public AgentCallNodeCreator(
            @org.springframework.context.annotation.Lazy AgentRuntime agentRuntime) {
        this.agentRuntime = agentRuntime;
    }

    /**
     * 返回本创建器负责的节点类型。
     *
     * @return AGENT_CALL
     */
    @Override
    public NodeType getType() {
        return NodeType.AGENT_CALL;
    }

    /**
     * 按配置创建子 Agent 调用节点实例并注入 Agent 运行时。
     *
     * @param config 节点配置，创建前已由工厂转换为本类型配置类
     * @return 子 Agent 调用节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        return AgentCallNode.builder()
                .config((AgentCallConfig) config)
                .agentRuntime(agentRuntime)
                .build();
    }
}
