package com.shiyu.ai.education.implementation.agent.graph;

import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.education.implementation.application.TrustedScoreAnalysisService;
import com.shiyu.ai.education.implementation.domain.model.QuestionBO;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.List;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.education.contract.agent.EduFieldKey;

/**
 * 评分分析节点（TRANSFORM）：只认服务端练习记录判分，绝不采信图输入里
 * 调用方可伪造的答对标记。无有效记录 ID 时不判分，仅报告题目数并等待服务端记录。
 */
@Slf4j
@Getter
@Setter
@SuppressWarnings("this-escape")
public class ScoreAnalysisNode extends BaseNode {

    /** 服务端核验器及幂等能力更新器。 */
    private final TrustedScoreAnalysisService analysis;

    /**
     * 注入服务端可信判分服务，节点只按已验证的答题记录更新学生能力值。
     *
     * @param analysis 校验答题归属并保证能力值更新幂等的服务
     */
    public ScoreAnalysisNode(TrustedScoreAnalysisService analysis) {
        super();
        this.getConfig().setNodeType(NodeType.TRANSFORM);
        this.getConfig().setNodeName("scoreAnalysis");
        this.analysis = analysis;
    }

    /**
     * 有正数 practiceRecordId 时走服务端可信判分并幂等更新能力值，
     * 得分不满 100 标记需要复习；无记录 ID 时直接返回未判分状态。
     *
     * <p>有记录 ID 但缺 actor 上下文时返回失败输出，不做任何判分。
     *
     * @param input 图输入，含 practiceQuestions、practiceRecordId 与 actor 上下文
     * @return 判分后含记录 ID、得分、知识点与是否已应用的输出；未判分时含题目数
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("ScoreAnalysisNode: 评分与分析");

        @SuppressWarnings("unchecked")
        List<QuestionBO> questions = input.getParameter(EduFieldKey.PRACTICE_QUESTIONS.key(), List.of());
        NodeOutput output = new NodeOutput();
        Object recordValue = input.getParameter(EduFieldKey.PRACTICE_RECORD_ID.key());
        if (recordValue instanceof Number number && number.longValue() > 0) {
            Object context = input.getParameter(FieldKey.KNOWLEDGE_ACCESS_CONTEXT);
            if (!(context instanceof ActorContext actor)) {
                output.setSuccess(false);
                output.setMsg("缺少可信学生上下文");
                output.addData(EduFieldKey.SCORE_ANALYSIS_DONE.key(), false);
                return output;
            }
            var trusted = analysis.analyze(actor, number.longValue());
            output.setSuccess(true);
            output.setMsg(trusted.applied() ? "服务端判分已应用" : "服务端判分已处理");
            output.addData(EduFieldKey.PRACTICE_RECORD_ID.key(), trusted.recordId());
            output.addData(EduFieldKey.PRACTICE_SCORE.key(), trusted.score());
            output.addData(EduFieldKey.KNOWLEDGE_ID.key(), trusted.knowledgeId());
            output.addData(EduFieldKey.SCORE_ANALYSIS_DONE.key(), true);
            output.addData(EduFieldKey.ANALYSIS_APPLIED.key(), trusted.applied());
            output.addData(EduFieldKey.REVIEW_NEEDED.key(), trusted.score() < 100D);
            return output;
        }
        // 图输入可能包含调用方可控制的 `correct` 标记，不能将其作为评分依据。
        output.setSuccess(true);
        output.setMsg("等待服务端判分记录");
        output.addData(EduFieldKey.QUESTION_COUNT.key(), questions.size());
        output.addData(EduFieldKey.REVIEW_NEEDED.key(), false);
        output.addData(EduFieldKey.SCORE_ANALYSIS_DONE.key(), false);
        return output;
    }

    /**
     * 声明入参：practiceQuestions、studentId、knowledgeId 由上游传入；
     * practiceRecordId 与旧版 answerResults 为可选 API 参数，后者不作评分依据。
     *
     * @return 五个参数的声明列表
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.previous("practiceQuestions", "array", "练习题列表"),
                NodeInputParam.previous("studentId", "number", "学生 ID"),
                NodeInputParam.previous("knowledgeId", "number", "知识点 ID"),
                NodeInputParam.apiOptional("practiceRecordId", "number",
                        "服务端练习记录 ID", null),
                NodeInputParam.apiOptional(
                        "answerResults",
                        "array",
                        "旧版客户端答题结果（不作为评分依据）",
                        null));
    }
}
