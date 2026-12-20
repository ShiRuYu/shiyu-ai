package com.shiyu.ai.education.implementation.agent.graph;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.education.implementation.domain.model.AbilityBO;
import com.shiyu.ai.education.implementation.domain.port.repository.AbilityRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.api.KnowledgePathPort;
import com.shiyu.ai.knowledge.contract.api.KnowledgeRelationPort;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.education.contract.agent.EduFieldKey;

/**
 * 前置知识检查节点（TRANSFORM）：列出目标知识点的直接前置，并检测其中缺失的前置 ID。
 *
 * <p>已掌握集合取自该学生的能力画像（AbilityRepository）：总体掌握度达到
 * {@link #MASTERY_THRESHOLD} 的知识点视为已掌握，与薄弱点判定（低于 60）互补；
 * 未传 studentId 时无从判定掌握情况，按空集合计算。查询各自兜底：任一查询抛错时
 * 该路结果降级为空（已掌握集合降级为空，即前置全按缺失计），节点仍返回成功。
 */
@Slf4j
@Getter
@Setter
@SuppressWarnings("this-escape")
public class PrereqCheckNode extends BaseNode {

    /** 知识关系端口，取目标知识点的直接前置列表。 */
    private final KnowledgeRelationPort knowledgeRelationService;
    /** 学习路径端口，检测目标知识点缺失的前置 ID。 */
    private final KnowledgePathPort knowledgePathService;
    /** 能力画像仓储，按学生读取各知识点总体掌握度，推导已掌握集合。 */
    private final AbilityRepository abilityRepository;

    /** 已掌握判定阈值：总体掌握度（0-100）达到此值视为已掌握，低于此值为薄弱点。 */
    static final double MASTERY_THRESHOLD = 60.0;

    /**
     * 注入知识关系、学习路径与能力画像三路依赖，节点名固定为 {@code prereqCheck}。
     *
     * @param knowledgeRelationService 知识关系端口，用于取直接前置列表
     * @param knowledgePathService 学习路径端口，用于检测缺失前置
     * @param abilityRepository 能力画像仓储，用于推导学生已掌握集合
     */
    public PrereqCheckNode(
            KnowledgeRelationPort knowledgeRelationService,
            KnowledgePathPort knowledgePathService,
            AbilityRepository abilityRepository) {
        super();
        this.getConfig().setNodeType(NodeType.TRANSFORM);
        this.getConfig().setNodeName("prereqCheck");
        this.knowledgeRelationService = knowledgeRelationService;
        this.knowledgePathService = knowledgePathService;
        this.abilityRepository = abilityRepository;
    }

    /**
     * 按 knowledgeId 查直接前置与缺失前置 ID，写入输出并标记是否存在缺失。
     *
     * <p>缺 knowledgeId 返回失败输出；缺 actor 上下文抛 {@link IllegalStateException}；
     * 各路查询自身的异常被吞掉并降级为空。传了 studentId 时，缺失检测扣除其已掌握
     * 的知识点；未传则按空的已掌握集合计算。
     *
     * @param input 图输入，含 knowledgeId、actor 上下文与可选的 studentId
     * @return 含前置列表、缺失前置 ID 列表与 hasMissingPrereqs 标记的成功输出
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("PrereqCheckNode: 检查前置知识");

        Long knowledgeId = input.getParameter(EduFieldKey.KNOWLEDGE_ID.key(), null);
        Long studentId = input.getParameter(EduFieldKey.STUDENT_ID.key(), null);

        if (knowledgeId == null) {
            NodeOutput err = new NodeOutput();
            err.setSuccess(false);
            err.setMsg("缺少 knowledgeId");
            return err;
        }
        ActorContext actor = input.getParameter(FieldKey.KNOWLEDGE_ACCESS_CONTEXT);
        if (actor == null) {
            throw new IllegalStateException("actor context is required");
        }

        // 1. 获取前置知识点列表
        List<KnowledgeResponse> prerequisites;
        try {
            prerequisites = knowledgeRelationService.getPrerequisites(actor, knowledgeId);
        } catch (Exception e) {
            log.warn("获取前置知识失败", e);
            prerequisites = Collections.emptyList();
        }

        // 2. 检测缺失前置（扣除学生已掌握的知识点）
        List<Long> missing;
        try {
            missing =
                    knowledgePathService.findMissingPrerequisites(
                            actor, knowledgeId, masteredKnowledgeIds(actor, studentId));
        } catch (Exception e) {
            log.warn("检测缺失前置失败", e);
            missing = Collections.emptyList();
        }

        NodeOutput output = new NodeOutput();
        output.setSuccess(true);
        output.setMsg("前置知识检查完成");
        output.addData(EduFieldKey.PREREQUISITES.key(), prerequisites);
        output.addData(EduFieldKey.MISSING_PREREQUISITE_IDS.key(), missing);
        output.addData(EduFieldKey.HAS_MISSING_PREREQS.key(), !missing.isEmpty());

        log.info("PrereqCheckNode: 前置知识={}个, 缺失={}个", prerequisites.size(), missing.size());
        return output;
    }

    /**
     * 推导学生已掌握的知识点集合：能力画像中总体掌握度达到 {@link #MASTERY_THRESHOLD}
     * 的知识点。未传 studentId、仓储无记录或查询抛错时返回空集合（前置全按缺失计）。
     *
     * @param actor 调用方上下文，其租户限定能力画像的读取范围
     * @param studentId 学生 ID，可为空
     * @return 已掌握知识点 ID 集合
     */
    private Set<Long> masteredKnowledgeIds(ActorContext actor, Long studentId) {
        if (studentId == null) {
            return Set.of();
        }
        try {
            List<AbilityBO> abilities =
                    abilityRepository.selectByStudent(actor.tenantId(), studentId);
            if (abilities == null) {
                return Set.of();
            }
            return abilities.stream()
                    .filter(
                            a ->
                                    a.getKnowledgeId() != null
                                            && a.getOverallMastery() != null
                                            && a.getOverallMastery() >= MASTERY_THRESHOLD)
                    .map(AbilityBO::getKnowledgeId)
                    .collect(Collectors.toSet());
        } catch (Exception e) {
            log.warn("查询已掌握知识点失败，按未掌握处理", e);
            return Set.of();
        }
    }

    /**
     * 声明 API 入参：knowledgeId 必填，studentId 可选（用于推导已掌握集合，未传按未掌握计）。
     *
     * @return 两个参数的声明列表
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.apiRequired("knowledgeId", "number", "知识点 ID"),
                NodeInputParam.apiOptional(
                        "studentId", "number", "学生 ID（可选，用于扣除已掌握前置）", null));
    }
}
