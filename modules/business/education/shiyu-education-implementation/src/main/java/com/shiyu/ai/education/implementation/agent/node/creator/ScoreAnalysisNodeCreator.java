package com.shiyu.ai.education.implementation.agent.node.creator;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.education.contract.agent.EducationNodeTypes;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.education.implementation.agent.graph.ScoreAnalysisNode;
import com.shiyu.ai.education.implementation.application.TrustedScoreAnalysisService;

import org.springframework.stereotype.Component;

/**
 * 评分分析节点的创建器：图配置引用 EducationNodeTypes.SCORE_ANALYSIS 类型时，
 * 由它用注入的服务端可信判分服务新建节点实例。
 */
@Component
public class ScoreAnalysisNodeCreator implements NodeCreator {

    /** 服务端可信判分服务，透传给新建的评分分析节点。 */
    private final TrustedScoreAnalysisService analysis;

    /**
     * 为图配置创建的评分节点注入同一个服务端可信判分处理器。
     *
     * @param analysis 校验答题归属并保证能力值更新幂等的服务
     */
    public ScoreAnalysisNodeCreator(TrustedScoreAnalysisService analysis) {
        this.analysis = analysis;
    }

    /**
     * 声明本创建器负责的节点类型。
     *
     * @return EducationNodeTypes.SCORE_ANALYSIS 类型常量
     */
    @Override
    public NodeType getType() {
        return EducationNodeTypes.SCORE_ANALYSIS;
    }

    /**
     * 新建 ScoreAnalysisNode 并套用图配置，覆盖构造时写入的默认节点名与类型。
     *
     * @param config 图配置中该节点的配置
     * @return 已套用图配置的新节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        ScoreAnalysisNode node = new ScoreAnalysisNode(analysis);
        node.setConfig(config);
        return node;
    }
}
