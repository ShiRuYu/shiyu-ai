package com.shiyu.ai.education.implementation.agent.node.creator;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.education.contract.agent.EducationNodeTypes;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.education.implementation.agent.graph.TeachNode;
import com.shiyu.ai.model.contract.api.ChatEngine;

import org.springframework.stereotype.Component;

/**
 * 教学讲解节点的创建器：图配置引用 EducationNodeTypes.EDUCATION_TEACH 类型时，由它用注入的依赖新建节点实例。
 */
@Component
public class TeachNodeCreator implements NodeCreator {

    /** 对话引擎，透传给新建的教学讲解节点。 */
    private final ChatEngine chatEngine;

    /**
     * 注入教学讲解节点所需的对话引擎，每次创建节点时透传。
     *
     * @param chatEngine 生成讲解用的对话引擎
     */
    public TeachNodeCreator(ChatEngine chatEngine) {
        this.chatEngine = chatEngine;
    }

    /**
     * 声明本创建器负责的节点类型。
     *
     * @return EducationNodeTypes.EDUCATION_TEACH 类型常量
     */
    @Override
    public NodeType getType() {
        return EducationNodeTypes.EDUCATION_TEACH;
    }

    /**
     * 新建 TeachNode 并套用图配置，覆盖构造时写入的默认节点名与类型。
     *
     * @param config 图配置中该节点的配置
     * @return 已套用图配置的新节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        TeachNode node = new TeachNode(chatEngine);
        node.setConfig(config);
        return node;
    }
}
