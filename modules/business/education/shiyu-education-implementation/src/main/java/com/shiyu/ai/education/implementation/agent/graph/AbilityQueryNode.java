package com.shiyu.ai.education.implementation.agent.graph;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.education.implementation.application.AbilityService;
import com.shiyu.ai.education.implementation.domain.AbilityValue;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.api.KnowledgePointPort;
import com.shiyu.ai.knowledge.contract.api.KnowledgeRelationPort;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.education.contract.agent.EduFieldKey;

/**
 * 能力查询节点（TRANSFORM）：查知识点详情、其前置知识点和学生在该知识点上的
 * Bloom 六维能力值，写入图上下文供教学、出题节点使用。无能力记录时总体掌握度按 0 计。
 */
@Slf4j
@Getter
@Setter
@SuppressWarnings("this-escape")
public class AbilityQueryNode extends BaseNode {

    /** 知识点查询端口，按 ID 取知识点名称与描述。 */
    private final KnowledgePointPort knowledgePointService;
    /** 知识关系端口，取目标知识点的直接前置列表。 */
    private final KnowledgeRelationPort knowledgeRelationService;
    /** 能力值服务，取学生在该知识点上的 Bloom 六维能力值。 */
    private final AbilityService abilityService;

    /**
     * 注入知识点、知识关系与能力值三路查询依赖，节点名固定为 {@code abilityQuery}。
     *
     * @param knowledgePointService 知识点查询端口
     * @param knowledgeRelationService 知识关系端口，用于取前置知识点
     * @param abilityService 学生能力值查询服务
     */
    public AbilityQueryNode(
            KnowledgePointPort knowledgePointService,
            KnowledgeRelationPort knowledgeRelationService,
            AbilityService abilityService) {
        super();
        this.getConfig().setNodeType(NodeType.TRANSFORM);
        this.getConfig().setNodeName("abilityQuery");
        this.knowledgePointService = knowledgePointService;
        this.knowledgeRelationService = knowledgeRelationService;
        this.abilityService = abilityService;
    }

    /**
     * 按 studentId 与 knowledgeId 查询知识点、前置列表与能力值并写入输出。
     *
     * <p>缺任一 ID 或知识点不存在时返回失败输出（不抛错）；缺 actor 上下文抛
     * {@link IllegalStateException}，因为三路查询都要按租户/用户做访问控制。
     *
     * @param input 图输入，含 studentId、knowledgeId 与 actor 上下文
     * @return 成功时含知识点、名称、描述、前置列表、能力值、总体掌握度及两个 ID 的输出
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("AbilityQueryNode: 查询能力值");

        Long studentId = input.getParameter(EduFieldKey.STUDENT_ID.key(), null);
        Long knowledgeId = input.getParameter(EduFieldKey.KNOWLEDGE_ID.key(), null);

        if (studentId == null || knowledgeId == null) {
            NodeOutput err = new NodeOutput();
            err.setSuccess(false);
            err.setMsg("缺少 studentId 或 knowledgeId");
            return err;
        }

        // 1. 查询知识点
        ActorContext actor = input.getParameter(FieldKey.KNOWLEDGE_ACCESS_CONTEXT);
        if (actor == null) {
            throw new IllegalStateException("actor context is required");
        }
        KnowledgeResponse knowledge = knowledgePointService.getResponse(actor, knowledgeId);
        if (knowledge == null) {
            NodeOutput err = new NodeOutput();
            err.setSuccess(false);
            err.setMsg("知识点不存在: " + knowledgeId);
            return err;
        }

        // 2. 查询前置知识
        List<KnowledgeResponse> prerequisites =
                knowledgeRelationService.getPrerequisites(actor, knowledgeId);

        // 3. 查询能力值
        AbilityValue ability = abilityService.get(actor, studentId, knowledgeId);
        double overallScore = ability != null ? ability.overallScore() : 0.0;

        NodeOutput output = new NodeOutput();
        output.setSuccess(true);
        output.setMsg("能力值查询成功");
        output.addData(EduFieldKey.KNOWLEDGE.key(), knowledge);
        output.addData(EduFieldKey.KNOWLEDGE_NAME.key(), knowledge.name());
        output.addData(EduFieldKey.KNOWLEDGE_DESC.key(), knowledge.description());
        output.addData(EduFieldKey.PREREQUISITES.key(), prerequisites);
        output.addData(EduFieldKey.ABILITY.key(), ability);
        output.addData(EduFieldKey.OVERALL_SCORE.key(), overallScore);
        output.addData(EduFieldKey.STUDENT_ID.key(), studentId);
        output.addData(EduFieldKey.KNOWLEDGE_ID.key(), knowledgeId);

        log.info(
                "AbilityQueryNode: 知识点={}, 掌握度={}%",
                knowledge.name(), String.format("%.1f", overallScore));
        return output;
    }

    /**
     * 声明 API 入参：studentId 与 knowledgeId 均为必填。
     *
     * @return 两个必填参数的声明列表
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.apiRequired("studentId", "number", "学生 ID"),
                NodeInputParam.apiRequired("knowledgeId", "number", "知识点 ID"));
    }
}
