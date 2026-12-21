package com.shiyu.ai.education.implementation.agent;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.tx.TransactionTemplateExecutor;
import com.shiyu.ai.education.implementation.domain.model.ExamBO;
import com.shiyu.ai.education.implementation.domain.QuestionPurpose;
import com.shiyu.ai.education.implementation.domain.QuestionType;
import com.shiyu.ai.education.implementation.domain.model.QuestionBO;
import com.shiyu.ai.education.implementation.domain.model.StudyPlanBO;
import com.shiyu.ai.education.implementation.domain.port.repository.ExamRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.ExamTakingRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.QuestionRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.StudyPlanItemRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.StudyPlanRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.knowledge.contract.api.KnowledgePathPort;
import com.shiyu.ai.knowledge.contract.api.KnowledgePointPort;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatResponse;

import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * 验证教育智能体：组卷收集知识点并持久化、LLM 试卷不可用时不落库、规划智能体校验目标并分发每日条目。
 */
class EducationAgentTest {
    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(1L), new UserId(2L), false);
    private static final KnowledgeResponse KNOWLEDGE =
            new KnowledgeResponse(
                    10L, "MATH", "函数", "函数概念", 2, "数学", "[]", List.of(), List.of(), List.of());

    @Test
    void examAgentCollectsKnowledgePersistsAndSurfacesLlmFailure() {
        ChatEngine chat = mock(ChatEngine.class);
        KnowledgePointPort points = mock(KnowledgePointPort.class);
        ExamRepository repo = mock(ExamRepository.class);
        ExamTakingRepository composition = mock(ExamTakingRepository.class);
        QuestionRepository questions = mock(QuestionRepository.class);
        when(points.getResponse(ACTOR, 10L)).thenReturn(KNOWLEDGE);
        when(points.getResponse(ACTOR, 11L)).thenThrow(new RuntimeException("missing"));
        when(chat.chat(any()))
                .thenReturn(ChatResponse.builder().success(true).content(VALID_PAPER_JSON).build());
        doAnswer(
                        invocation -> {
                            ((ExamBO) invocation.getArgument(1)).setId(99L);
                            return 1;
                        })
                .when(repo)
                .insert(eq(new TenantId(1L)), any(ExamBO.class));
        when(composition.insertSection(
                        eq(new TenantId(1L)), eq(99L), anyString(), anyInt(), any(BigDecimal.class)))
                .thenReturn(11L, 12L);
        AtomicLong questionIds = new AtomicLong(100L);
        doAnswer(
                        invocation -> {
                            ((QuestionBO) invocation.getArgument(1))
                                    .setId(questionIds.getAndIncrement());
                            return 1;
                        })
                .when(questions)
                .insert(eq(new TenantId(1L)), any(QuestionBO.class));

        ExamAgent agent = new ExamAgent(chat, points, repo, composition, questions, passthroughTransactions());
        ExamBO exam = agent.generateExam(ACTOR, "MATH", 8, List.of(10L, 11L), 45, 7L);
        assertEquals(99L, exam.getId());
        assertEquals("MATH", exam.getSubjectCode());
        // 总分是 LLM 返回的各题分值之和，不再写死 100；起止时间已落库，可直接发布。
        assertEquals(18, exam.getTotalScore());
        assertEquals(0, exam.getStatus());
        assertEquals("函数单元测验", exam.getName());
        assertNotNull(exam.getStartTime());
        assertNotNull(exam.getEndTime());
        assertEquals(Duration.ofMinutes(45), Duration.between(exam.getStartTime(), exam.getEndTime()));
        verify(repo).insert(eq(new TenantId(1L)), any(ExamBO.class));
        verify(composition, times(2))
                .insertSection(eq(new TenantId(1L)), eq(99L), anyString(), anyInt(), any(BigDecimal.class));
        verify(questions, times(4)).insert(eq(new TenantId(1L)), any(QuestionBO.class));
        verify(composition, times(4))
                .insertQuestionLink(
                        eq(new TenantId(1L)), eq(99L), anyLong(), anyLong(), anyInt(), any(BigDecimal.class));
        // 落库的题目均为同科、同年级的保密选择题，满足发布校验。
        verify(questions, times(4))
                .insert(
                        eq(new TenantId(1L)),
                        argThat(
                                q ->
                                        q.getType() == QuestionType.CHOICE
                                                && q.getPurpose() == QuestionPurpose.EXAM_PRIVATE
                                                && "MATH".equals(q.getSubjectCode())
                                                && Integer.valueOf(8).equals(q.getGrade())
                                                && Integer.valueOf(1).equals(q.getStatus())));

        when(chat.chat(any()))
                .thenReturn(ChatResponse.builder().success(false).errorMessage("down").build());
        assertThrows(
                RuntimeException.class,
                () -> agent.generateExam(ACTOR, "MATH", 8, List.of(), 30, 7L));
    }

    @Test
    void examAgentFailsWithoutPersistingWhenLlmPaperIsUnusable() {
        ChatEngine chat = mock(ChatEngine.class);
        KnowledgePointPort points = mock(KnowledgePointPort.class);
        ExamRepository repo = mock(ExamRepository.class);
        ExamTakingRepository composition = mock(ExamTakingRepository.class);
        QuestionRepository questions = mock(QuestionRepository.class);
        ExamAgent agent = new ExamAgent(chat, points, repo, composition, questions, passthroughTransactions());

        // 非 JSON 内容：明确失败，不落空考试。
        when(chat.chat(any()))
                .thenReturn(ChatResponse.builder().success(true).content("ok").build());
        assertThrows(
                RuntimeException.class,
                () -> agent.generateExam(ACTOR, "MATH", 8, List.of(), 30, 7L));

        // 题目缺答案的 JSON：同样明确失败。
        when(chat.chat(any()))
                .thenReturn(
                        ChatResponse.builder()
                                .success(true)
                                .content(
                                        "{\"sections\":[{\"name\":\"选择题\",\"difficulty\":1,"
                                                + "\"questions\":[{\"title\":\"题干\",\"options\":[\"1\",\"2\",\"3\",\"4\"],"
                                                + "\"score\":3}]}]}")
                                .build());
        assertThrows(
                RuntimeException.class,
                () -> agent.generateExam(ACTOR, "MATH", 8, List.of(), 30, 7L));

        verify(repo, never()).insert(any(), any());
        verify(composition, never())
                .insertSection(any(), anyLong(), anyString(), anyInt(), any(BigDecimal.class));
        verify(questions, never()).insert(any(), any());
    }

    @Test
    void examAgentToleratesNullKnowledgeIdsAndNullLlmResponse() {
        ChatEngine chat = mock(ChatEngine.class);
        KnowledgePointPort points = mock(KnowledgePointPort.class);
        ExamRepository repo = mock(ExamRepository.class);
        ExamTakingRepository composition = mock(ExamTakingRepository.class);
        QuestionRepository questions = mock(QuestionRepository.class);
        ExamAgent agent =
                new ExamAgent(chat, points, repo, composition, questions, passthroughTransactions());

        // knowledgeIds 为 null、含 null 元素都不应 NPE，照常组卷落库。
        when(chat.chat(any()))
                .thenReturn(ChatResponse.builder().success(true).content(VALID_PAPER_JSON).build());
        doAnswer(
                        invocation -> {
                            ((ExamBO) invocation.getArgument(1)).setId(100L);
                            return 1;
                        })
                .when(repo)
                .insert(eq(new TenantId(1L)), any(ExamBO.class));
        when(composition.insertSection(
                        eq(new TenantId(1L)), eq(100L), anyString(), anyInt(), any(BigDecimal.class)))
                .thenReturn(21L, 22L);
        AtomicLong questionIds = new AtomicLong(200L);
        doAnswer(
                        invocation -> {
                            ((QuestionBO) invocation.getArgument(1))
                                    .setId(questionIds.getAndIncrement());
                            return 1;
                        })
                .when(questions)
                .insert(eq(new TenantId(1L)), any(QuestionBO.class));

        assertEquals(100L, agent.generateExam(ACTOR, "MATH", 8, null, 30, 7L).getId());
        assertEquals(
                100L,
                agent.generateExam(ACTOR, "MATH", 8, Arrays.asList(null, null), 30, 7L).getId());
        verify(points, never()).getResponse(any(), any());

        // LLM 响应为 null：明确失败（而非 NPE），且不再落库。
        when(chat.chat(any())).thenReturn(null);
        RuntimeException failure =
                assertThrows(
                        RuntimeException.class,
                        () -> agent.generateExam(ACTOR, "MATH", 8, null, 30, 7L));
        assertEquals("AI 组卷服务暂时不可用，请稍后重试", failure.getMessage());
        verify(repo, times(2)).insert(any(), any());
    }

    @Test
    void examAgentCallsLlmBeforeOpeningPersistTransaction() {
        ChatEngine chat = mock(ChatEngine.class);
        KnowledgePointPort points = mock(KnowledgePointPort.class);
        ExamRepository repo = mock(ExamRepository.class);
        ExamTakingRepository composition = mock(ExamTakingRepository.class);
        QuestionRepository questions = mock(QuestionRepository.class);
        TransactionTemplateExecutor transactions = passthroughTransactions();
        ExamAgent agent = new ExamAgent(chat, points, repo, composition, questions, transactions);
        when(chat.chat(any()))
                .thenReturn(ChatResponse.builder().success(true).content(VALID_PAPER_JSON).build());
        doAnswer(
                        invocation -> {
                            ((ExamBO) invocation.getArgument(1)).setId(101L);
                            return 1;
                        })
                .when(repo)
                .insert(eq(new TenantId(1L)), any(ExamBO.class));
        when(composition.insertSection(
                        eq(new TenantId(1L)), eq(101L), anyString(), anyInt(), any(BigDecimal.class)))
                .thenReturn(31L, 32L);
        AtomicLong questionIds = new AtomicLong(300L);
        doAnswer(
                        invocation -> {
                            ((QuestionBO) invocation.getArgument(1))
                                    .setId(questionIds.getAndIncrement());
                            return 1;
                        })
                .when(questions)
                .insert(eq(new TenantId(1L)), any(QuestionBO.class));

        agent.generateExam(ACTOR, "MATH", 8, List.of(), 30, 7L);

        // 同步 LLM 调用必须发生在开启落库事务之前，事务内只有落库。
        InOrder order = inOrder(chat, transactions, repo);
        order.verify(chat).chat(any());
        order.verify(transactions).executeNew(any());
        order.verify(repo).insert(eq(new TenantId(1L)), any(ExamBO.class));
    }

    /** 直通事务执行器：直接执行动作，模拟事务内落库（真实事务边界由集成环境保证）。 */
    @SuppressWarnings("unchecked")
    private static TransactionTemplateExecutor passthroughTransactions() {
        TransactionTemplateExecutor transactions = mock(TransactionTemplateExecutor.class);
        when(transactions.executeNew(any()))
                .thenAnswer(invocation -> ((Supplier<Object>) invocation.getArgument(0)).get());
        return transactions;
    }

    /** 两大题、共 4 道选择题的有效试卷 JSON，总分 3+4+5+6=18。 */
    private static final String VALID_PAPER_JSON =
            "{\"name\":\"函数单元测验\",\"sections\":["
                    + "{\"name\":\"选择题（基础）\",\"difficulty\":1,\"questions\":["
                    + "{\"title\":\"1+1=?\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"answer\":\"B\",\"score\":3,\"analysis\":\"基础加法\"},"
                    + "{\"title\":\"2+2=?\",\"options\":[\"2\",\"3\",\"4\",\"5\"],\"answer\":\"C\",\"score\":4,\"analysis\":\"基础加法\"}]},"
                    + "{\"name\":\"选择题（中等）\",\"difficulty\":2,\"questions\":["
                    + "{\"title\":\"x+1=2，则 x=?\",\"options\":[\"0\",\"1\",\"2\",\"3\"],\"answer\":\"B\",\"score\":5,\"analysis\":\"移项\"},"
                    + "{\"title\":\"2x=6，则 x=?\",\"options\":[\"1\",\"2\",\"3\",\"4\"],\"answer\":\"C\",\"score\":6,\"analysis\":\"系数化为 1\"}]}]}";

    @Test
    void plannerAgentValidatesTargetAndDistributesDailyItems() {
        KnowledgePointPort points = mock(KnowledgePointPort.class);
        KnowledgePathPort paths = mock(KnowledgePathPort.class);
        StudyPlanRepository plans = mock(StudyPlanRepository.class);
        StudyPlanItemRepository items = mock(StudyPlanItemRepository.class);
        when(points.getResponse(ACTOR, 10L)).thenReturn(KNOWLEDGE);
        when(paths.generatePath(ACTOR, 10L)).thenReturn(List.of(8L, 9L, 10L));
        doAnswer(
                        invocation -> {
                            ((StudyPlanBO) invocation.getArgument(1)).setId(55L);
                            return 1;
                        })
                .when(plans)
                .insert(eq(new TenantId(1L)), any(StudyPlanBO.class));

        PlannerAgent agent = new PlannerAgent(points, paths, plans, items);
        StudyPlanBO result =
                agent.generatePlan(
                        ACTOR, 2L, 10L, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 5));
        assertEquals(55L, result.getId());
        assertEquals(0, result.getStatus());
        // 落库并返回的是构造出的 plan 本体：带 targetKnowledgeId 与目标知识点名，不再丢弃。
        assertEquals(10L, result.getTargetKnowledgeId());
        assertEquals("学习计划: 函数", result.getName());
        assertEquals(2L, result.getStudentId());
        verify(plans)
                .insert(
                        eq(new TenantId(1L)),
                        argThat(
                                plan ->
                                        Long.valueOf(10L).equals(plan.getTargetKnowledgeId())
                                                && "学习计划: 函数".equals(plan.getName())));
        verify(items).insertBatch(eq(new TenantId(1L)), argThat(list -> list.size() == 3));

        when(points.getResponse(ACTOR, 99L)).thenReturn(null);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        agent.generatePlan(
                                ACTOR,
                                2L,
                                99L,
                                LocalDate.of(2026, 1, 1),
                                LocalDate.of(2026, 1, 2)));
    }
}
