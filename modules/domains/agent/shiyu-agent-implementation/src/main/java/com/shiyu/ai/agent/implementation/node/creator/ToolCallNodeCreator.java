package com.shiyu.ai.agent.implementation.node.creator;

import com.shiyu.ai.agent.contract.node.*;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.agent.implementation.node.tool.ToolCallConfig;
import com.shiyu.ai.agent.implementation.node.tool.ToolCallNode;
import com.shiyu.ai.agent.implementation.runtime.service.ToolExecutionPipeline;
import com.shiyu.ai.tooling.contract.api.ToolService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 工具调用节点（{@link NodeType#TOOL_CALL}）的工厂：把图配置与注入的工具服务、
 * 工具执行流水线组装成 {@link ToolCallNode}，供节点注册表按类型创建实例。
 */
@Component
public class ToolCallNodeCreator implements NodeCreator {
    /** 工具服务，创建节点时透传给 ToolCallNode 查找并调用目标工具。 */
    private final ToolService toolService;
    /** 工具执行流水线，透传给 ToolCallNode；经单参构造创建时为 null。 */
    private final ToolExecutionPipeline executionPipeline;

    /**
     * 仅注入工具服务的构造（无执行流水线），主要供测试或手动组装使用。
     *
     * @param toolService 工具服务，节点执行时用它调用目标工具
     */
    public ToolCallNodeCreator(ToolService toolService) {
        this(toolService, null);
    }

    /**
     * Spring 注入构造。
     *
     * @param toolService 工具服务，节点执行时用它调用目标工具
     * @param executionPipeline 工具执行流水线，承载调用前后的校验与拦截
     */
    @Autowired
    public ToolCallNodeCreator(ToolService toolService, ToolExecutionPipeline executionPipeline) {
        this.toolService = toolService;
        this.executionPipeline = executionPipeline;
    }

    /**
     * 返回本工厂负责的节点类型。
     *
     * @return 恒为 {@link NodeType#TOOL_CALL}
     */
    @Override
    public NodeType getType() {
        return NodeType.TOOL_CALL;
    }

    /**
     * 将通用配置强转为 {@link ToolCallConfig}，连同工具服务与执行流水线构建节点；
     * 配置类型不符时抛 {@link ClassCastException}。
     *
     * @param config 图中该节点的配置，须为 ToolCallConfig
     * @return 新建的 ToolCallNode
     */
    @Override
    public BaseNode create(NodeConfig config) {
        return ToolCallNode.builder()
                .config((ToolCallConfig) config)
                .toolService(toolService)
                .executionPipeline(executionPipeline)
                .build();
    }
}
