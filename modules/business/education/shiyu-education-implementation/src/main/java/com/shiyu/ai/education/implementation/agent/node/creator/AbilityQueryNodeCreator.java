package com.shiyu.ai.education.implementation.agent.node.creator;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.education.contract.agent.EducationNodeTypes;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.education.implementation.agent.graph.AbilityQueryNode;
import com.shiyu.ai.education.implementation.application.AbilityService;
import com.shiyu.ai.knowledge.contract.api.KnowledgePointPort;
import com.shiyu.ai.knowledge.contract.api.KnowledgeRelationPort;

import org.springframework.stereotype.Component;

/**
 * 能力查询节点的创建器：图配置引用 EducationNodeTypes.ABILITY_QUERY 类型时，由它用注入的依赖新建节点实例。
 */
@Component
public class AbilityQueryNodeCreator implements NodeCreator {

    /** 知识点查询端口，透传给新建的能力查询节点。 */
    private final KnowledgePointPort knowledgePointService;
    /** 知识关系端口，透传给新建的能力查询节点。 */
    private final KnowledgeRelationPort knowledgeRelationService;
    /** 能力值服务，透传给新建的能力查询节点。 */
    private final AbilityService abilityService;

    /**
     * 注入能力查询节点所需的三路查询依赖，每次创建节点时透传。
     *
     * @param knowledgePointService 知识点查询端口
     * @param knowledgeRelationService 知识关系端口
     * @param abilityService 学生能力值查询服务
     */
    public AbilityQueryNodeCreator(
            KnowledgePointPort knowledgePointService,
            KnowledgeRelationPort knowledgeRelationService,
            AbilityService abilityService) {
        this.knowledgePointService = knowledgePointService;
        this.knowledgeRelationService = knowledgeRelationService;
        this.abilityService = abilityService;
    }

    /**
     * 声明本创建器负责的节点类型。
     *
     * @return EducationNodeTypes.ABILITY_QUERY 类型常量
     */
    @Override
    public NodeType getType() {
        return EducationNodeTypes.ABILITY_QUERY;
    }

    /**
     * 新建 AbilityQueryNode 并套用图配置，覆盖构造时写入的默认节点名与类型。
     *
     * @param config 图配置中该节点的配置
     * @return 已套用图配置的新节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        AbilityQueryNode node =
                new AbilityQueryNode(
                        knowledgePointService, knowledgeRelationService, abilityService);
        node.setConfig(config);
        return node;
    }
}
