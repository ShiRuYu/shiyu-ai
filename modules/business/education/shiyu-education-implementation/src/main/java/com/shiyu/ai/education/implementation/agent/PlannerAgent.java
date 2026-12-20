package com.shiyu.ai.education.implementation.agent;

import com.shiyu.ai.education.implementation.domain.enums.StudyPlanItemStatus;
import com.shiyu.ai.education.implementation.domain.enums.StudyPlanStatus;
import com.shiyu.ai.education.implementation.domain.model.StudyPlanBO;
import com.shiyu.ai.education.implementation.domain.model.StudyPlanItemBO;
import com.shiyu.ai.education.implementation.domain.port.repository.StudyPlanItemRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.StudyPlanRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.knowledge.contract.api.KnowledgePathPort;
import com.shiyu.ai.knowledge.contract.api.KnowledgePointPort;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * 学习计划生成器：取目标知识点的前置学习路径，把路径上的知识点按天摊到起止日期内，
 * 落库计划与每日明细。不调用 LLM，排期是纯日期均分。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PlannerAgent {

    /** 知识点查询端口，校验目标知识点存在并取其名称。 */
    private final KnowledgePointPort knowledgePointService;
    /** 学习路径端口，生成目标知识点的前置知识拓扑路径。 */
    private final KnowledgePathPort knowledgePathService;
    /** 学习计划仓储，落库计划本体。 */
    private final StudyPlanRepository studyPlanRepository;
    /** 计划明细仓储，批量落库按天分配的知识点任务。 */
    private final StudyPlanItemRepository studyPlanItemRepository;

    /**
     * 生成学习计划
     *
     * @param studentId 学生 ID
     * @param targetKnowledgeId 目标知识点 ID
     * @param startDate 开始日期
     * @param endDate 结束日期
     * @return 生成的学习计划
     */
    public StudyPlanBO generatePlan(
            ActorContext actor,
            Long studentId,
            Long targetKnowledgeId,
            LocalDate startDate,
            LocalDate endDate) {
        log.info(
                "PlannerAgent.generatePlan: studentIdPresent={}, targetKnowledgeIdPresent={}",
                studentId != null,
                targetKnowledgeId != null);

        // 1. 获取知识点详情
        KnowledgeResponse target = knowledgePointService.getResponse(actor, targetKnowledgeId);
        if (target == null) {
            throw new IllegalArgumentException("目标知识点不存在: " + targetKnowledgeId);
        }

        // 2. 获取学习路径（前置知识拓扑排序）
        List<Long> path = knowledgePathService.generatePath(actor, targetKnowledgeId);

        // 3. 构建学习计划
        StudyPlanBO plan = new StudyPlanBO();
        plan.setStudentId(studentId);
        plan.setTargetKnowledgeId(targetKnowledgeId);
        plan.setName("学习计划: " + target.name());
        plan.setStartDate(startDate);
        plan.setEndDate(endDate);
        plan.setStatus(StudyPlanStatus.ACTIVE.getCode());
        // 落库上面构造的 plan 本体（含 targetKnowledgeId 与带目标名的计划名），主键回填到 plan.id。
        studyPlanRepository.insert(actor.tenantId(), plan);

        // 4. 生成每日任务
        List<StudyPlanItemBO> items =
                generatePlanItems(
                        plan.getId(),
                        path.size() > 0 ? path : List.of(targetKnowledgeId),
                        startDate,
                        endDate);
        // 批量落库每日任务明细
        studyPlanItemRepository.insertBatch(actor.tenantId(), items);
        log.info("PlannerAgent: {} 条计划明细已持久化", items.size());

        log.info(
                "PlannerAgent.generatePlan: 计划创建完成, planIdPresent={}, totalDays={}",
                plan.getId() != null,
                ChronoUnit.DAYS.between(startDate, endDate));
        return plan;
    }

    /** 根据总天数和知识点数量，生成按天分配的学习计划 */
    private List<StudyPlanItemBO> generatePlanItems(
            Long planId, List<Long> knowledgeIds, LocalDate startDate, LocalDate endDate) {
        List<StudyPlanItemBO> items = new ArrayList<>();
        long totalDays = ChronoUnit.DAYS.between(startDate, endDate) + 1;
        int knowledgeCount = knowledgeIds.size();
        int daysPerKnowledge = Math.max(1, (int) (totalDays / knowledgeCount));

        LocalDate currentDate = startDate;
        int orderNo = 0;
        for (Long knowledgeId : knowledgeIds) {
            StudyPlanItemBO item = new StudyPlanItemBO();
            item.setPlanId(planId);
            item.setKnowledgeId(knowledgeId);
            item.setPlanDate(currentDate);
            item.setOrderNo(orderNo++);
            item.setStatus(StudyPlanItemStatus.PENDING.getCode());
            items.add(item);

            // 跳到下一个知识点的计划日期
            if (currentDate.plusDays(daysPerKnowledge).isBefore(endDate)
                    || items.size() == knowledgeCount) {
                currentDate = currentDate.plusDays(daysPerKnowledge);
            }
        }
        return items;
    }
}
