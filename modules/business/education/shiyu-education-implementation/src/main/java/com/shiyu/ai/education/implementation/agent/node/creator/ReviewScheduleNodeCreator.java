package com.shiyu.ai.education.implementation.agent.node.creator;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeConfig;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.education.contract.agent.EducationNodeTypes;
import com.shiyu.ai.agent.contract.node.creator.NodeCreator;
import com.shiyu.ai.education.implementation.agent.graph.ReviewScheduleNode;
import com.shiyu.ai.education.implementation.domain.ReviewScheduler;
import com.shiyu.ai.education.implementation.domain.port.repository.ReviewTaskRepository;

import org.springframework.stereotype.Component;

/**
 * 复习安排节点的创建器：图配置引用 EducationNodeTypes.REVIEW_SCHEDULE 类型时，由它用注入的依赖新建节点实例。
 */
@Component
public class ReviewScheduleNodeCreator implements NodeCreator {

    /** 复习排期器，透传给新建的复习安排节点。 */
    private final ReviewScheduler reviewScheduler;
    /** 复习任务仓储，透传给新建的复习安排节点。 */
    private final ReviewTaskRepository reviewTaskRepository;

    /**
     * 注入复习安排节点所需的排期器与仓储，每次创建节点时透传。
     *
     * @param reviewScheduler 按遗忘曲线计算复习日期的排期器
     * @param reviewTaskRepository 复习任务仓储
     */
    public ReviewScheduleNodeCreator(
            ReviewScheduler reviewScheduler,
            ReviewTaskRepository reviewTaskRepository) {
        this.reviewScheduler = reviewScheduler;
        this.reviewTaskRepository = reviewTaskRepository;
    }

    /**
     * 声明本创建器负责的节点类型。
     *
     * @return EducationNodeTypes.REVIEW_SCHEDULE 类型常量
     */
    @Override
    public NodeType getType() {
        return EducationNodeTypes.REVIEW_SCHEDULE;
    }

    /**
     * 新建 ReviewScheduleNode 并套用图配置，覆盖构造时写入的默认节点名与类型。
     *
     * @param config 图配置中该节点的配置
     * @return 已套用图配置的新节点实例
     */
    @Override
    public BaseNode create(NodeConfig config) {
        ReviewScheduleNode node =
                new ReviewScheduleNode(reviewScheduler, reviewTaskRepository);
        node.setConfig(config);
        return node;
    }
}
