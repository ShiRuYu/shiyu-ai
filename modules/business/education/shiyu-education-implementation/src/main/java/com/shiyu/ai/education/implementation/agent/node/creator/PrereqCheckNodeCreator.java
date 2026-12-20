package com.shiyu.ai.education.implementation.agent.node.creator;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.education.contract.agent.EducationNodeTypes;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.education.implementation.agent.graph.PrereqCheckNode;
import com.shiyu.ai.education.implementation.domain.port.repository.AbilityRepository;
import com.shiyu.ai.knowledge.contract.api.KnowledgePathPort;
import com.shiyu.ai.knowledge.contract.api.KnowledgeRelationPort;

import org.springframework.stereotype.Component;

/**
 * 前置知识检查节点的创建器：图配置引用 EducationNodeTypes.PREREQ_CHECK 类型时，由它用注入的依赖新建节点实例。
 */
@Component
public class PrereqCheckNodeCreator implements NodeCreator {

    /** 知识关系端口，透传给新建的前置检查节点。 */
    private final KnowledgeRelationPort knowledgeRelationService;
    /** 学习路径端口，透传给新建的前置检查节点。 */
    private final KnowledgePathPort knowledgePathService;
    /** 能力画像仓储，透传给新建的前置检查节点，用于推导已掌握集合。 */
    private final AbilityRepository abilityRepository;

    /**
     * 注入前置检查节点所需的三路依赖，每次创建节点时透传。
     *
     * @param knowledgeRelationService 知识关系端口
     * @param knowledgePathService 学习路径端口
     * @param abilityRepository 能力画像仓储
     */
    public PrereqCheckNodeCreator(
            KnowledgeRelationPort knowledgeRelationService,
            KnowledgePathPort knowledgePathService,
            AbilityRepository abilityRepository) {
        this.knowledgeRelationService = knowledgeRelationService;
        this.knowledgePathService = knowledgePathService;
        this.abilityRepository = abilityRepository;
    }

    /**
     * 声明本创建器负责的节点类型。
     *
     * @return EducationNodeTypes.PREREQ_CHECK 类型常量
     */
    @Override
    public NodeType getType() {
        return EducationNodeTypes.PREREQ_CHECK;
    }

    /**
     * 新建 PrereqCheckNode 并套用图配置，覆盖构造时写入的默认节点名与类型。
     *
     * @param config 图配置中该节点的配置
     * @return 已套用图配置的新节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        PrereqCheckNode node =
                new PrereqCheckNode(
                        knowledgeRelationService, knowledgePathService, abilityRepository);
        node.setConfig(config);
        return node;
    }
}
