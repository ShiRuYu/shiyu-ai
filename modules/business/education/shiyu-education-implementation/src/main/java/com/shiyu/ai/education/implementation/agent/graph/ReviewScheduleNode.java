package com.shiyu.ai.education.implementation.agent.graph;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.shiyu.ai.agent.contract.node.BaseNode;
import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeInputParam;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.agent.contract.node.NodeType;
import com.shiyu.ai.education.implementation.domain.ReviewScheduler;
import com.shiyu.ai.education.implementation.domain.enums.ReviewTaskStatus;
import com.shiyu.ai.education.implementation.domain.model.ReviewTaskBO;
import com.shiyu.ai.education.implementation.domain.port.repository.ReviewTaskRepository;
import com.shiyu.ai.kernel.context.ActorContext;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.List;
import com.shiyu.ai.agent.contract.node.NodeFields.FieldKey;
import com.shiyu.ai.education.contract.agent.EduFieldKey;

/**
 * 复习安排节点（TRANSFORM）：学习完成后按艾宾浩斯遗忘曲线生成多轮复习日期，
 * 逐轮落库为待完成的复习任务，并把任务与日期写回图上下文。
 */
@Slf4j
@Getter
@Setter
@SuppressWarnings("this-escape")
public class ReviewScheduleNode extends BaseNode {

    /** 复习排期器，按遗忘曲线算出各轮复习日期；不参与 JSON 序列化。 */
    @JsonIgnore private final ReviewScheduler reviewScheduler;

    /** 复习任务仓储，逐轮落库待完成的复习任务。 */
    private final ReviewTaskRepository reviewTaskRepository;

    /**
     * 注入排期器与复习任务仓储，节点名固定为 {@code reviewSchedule}。
     *
     * @param reviewScheduler 按遗忘曲线计算各轮复习日期的排期器
     * @param reviewTaskRepository 复习任务仓储，用于落库各轮任务
     */
    public ReviewScheduleNode(
            ReviewScheduler reviewScheduler,
            ReviewTaskRepository reviewTaskRepository) {
        super();
        this.getConfig().setNodeType(NodeType.TRANSFORM);
        this.getConfig().setNodeName("reviewSchedule");
        this.reviewScheduler = reviewScheduler;
        this.reviewTaskRepository = reviewTaskRepository;
    }

    /**
     * 以当前时刻为学习完成时间排期，把每一轮复习落库为 PENDING 任务。
     *
     * <p>缺 actor 上下文抛 {@link IllegalStateException}；缺 studentId 或
     * knowledgeId 返回失败输出。重复执行会重复落库，无去重。
     *
     * @param input 图输入，含 studentId、knowledgeId 与 actor 上下文
     * @return 含已落库任务、各轮复习日期与轮数的成功输出
     */
    @Override
    protected NodeOutput doExecute(NodeInput input) throws Exception {
        log.info("ReviewScheduleNode: 安排复习");

        Long studentId = input.getParameter(EduFieldKey.STUDENT_ID.key(), null);
        Long knowledgeId = input.getParameter(EduFieldKey.KNOWLEDGE_ID.key(), null);
        ActorContext actor = input.getParameter(FieldKey.KNOWLEDGE_ACCESS_CONTEXT);
        if (actor == null) {
            throw new IllegalStateException("actor context is required");
        }

        if (studentId == null || knowledgeId == null) {
            NodeOutput err = new NodeOutput();
            err.setSuccess(false);
            err.setMsg("缺少 studentId 或 knowledgeId");
            return err;
        }

        // 使用 ReviewScheduler 生成艾宾浩斯复习计划
        List<ReviewScheduler.ReviewTask> scheduledTasks =
                reviewScheduler.scheduleAfterLearning(studentId, knowledgeId, Instant.now());

        // 持久化复习任务
        List<ReviewTaskBO> savedTasks =
                scheduledTasks.stream()
                        .map(
                                task -> {
                                    ReviewTaskBO rt = new ReviewTaskBO();
                                    rt.setStudentId(task.studentId());
                                    rt.setKnowledgeId(task.knowledgeId());
                                    rt.setReviewDate(task.reviewDate());
                                    rt.setReviewRound(task.reviewRound());
                                    rt.setStatus(ReviewTaskStatus.PENDING.getCode());
                                    reviewTaskRepository.insert(actor.tenantId(), rt);
                                    return rt;
                                })
                        .toList();

        List<java.time.LocalDate> reviewDates =
                scheduledTasks.stream().map(ReviewScheduler.ReviewTask::reviewDate).toList();

        NodeOutput output = new NodeOutput();
        output.setSuccess(true);
        output.setMsg("复习安排完成");
        output.addData(EduFieldKey.REVIEW_TASKS.key(), savedTasks);
        output.addData(EduFieldKey.REVIEW_DATES.key(), reviewDates);
        output.addData(EduFieldKey.REVIEW_COUNT.key(), savedTasks.size());
        output.addData(EduFieldKey.REVIEW_SCHEDULED.key(), true);

        log.info("ReviewScheduleNode: 安排了 {} 轮复习", savedTasks.size());
        return output;
    }

    /**
     * 声明入参：studentId 与 knowledgeId 均由上游节点传入。
     *
     * @return 两个上游参数的声明列表
     */
    @Override
    public java.util.List<NodeInputParam> getRequiredInputs() {
        return java.util.List.of(
                NodeInputParam.previous("studentId", "number", "学生 ID"),
                NodeInputParam.previous("knowledgeId", "number", "知识点 ID"));
    }
}
