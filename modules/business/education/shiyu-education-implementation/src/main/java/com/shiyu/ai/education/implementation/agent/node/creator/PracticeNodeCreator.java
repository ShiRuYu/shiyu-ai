package com.shiyu.ai.education.implementation.agent.node.creator;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.education.contract.agent.EducationNodeTypes;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.education.implementation.agent.graph.PracticeNode;
import com.shiyu.ai.education.implementation.domain.port.repository.QuestionRepository;
import com.shiyu.ai.model.contract.api.ChatEngine;

import org.springframework.stereotype.Component;

/**
 * 教育出题节点的创建器：图配置引用 EducationNodeTypes.EDUCATION_PRACTICE 类型时，由它用注入的依赖新建节点实例。
 */
@Component
public class PracticeNodeCreator implements NodeCreator {

    /** 对话引擎，透传给新建的出题节点。 */
    private final ChatEngine chatEngine;

    /** 题目仓储，用于落库练习题。 */
    private final QuestionRepository questionRepository;

    /**
     * 注入出题节点所需的对话引擎与题目仓储，每次创建节点时透传。
     *
     * @param chatEngine 出题用的对话引擎
     * @param questionRepository 题目仓储，出题节点用它落库练习题
     */
    public PracticeNodeCreator(ChatEngine chatEngine, QuestionRepository questionRepository) {
        this.chatEngine = chatEngine;
        this.questionRepository = questionRepository;
    }

    /**
     * 声明本创建器负责的节点类型。
     *
     * @return EducationNodeTypes.EDUCATION_PRACTICE 类型常量
     */
    @Override
    public NodeType getType() {
        return EducationNodeTypes.EDUCATION_PRACTICE;
    }

    /**
     * 新建 PracticeNode 并套用图配置，覆盖构造时写入的默认节点名与类型。
     *
     * @param config 图配置中该节点的配置
     * @return 已套用图配置的新节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        PracticeNode node = new PracticeNode(chatEngine, questionRepository);
        node.setConfig(config);
        return node;
    }
}
