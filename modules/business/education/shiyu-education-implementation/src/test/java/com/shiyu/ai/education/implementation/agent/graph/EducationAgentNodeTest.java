package com.shiyu.ai.education.implementation.agent.graph;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.shiyu.ai.agent.contract.node.NodeInput;
import com.shiyu.ai.agent.contract.node.NodeOutput;
import com.shiyu.ai.education.implementation.application.AbilityService;
import com.shiyu.ai.education.implementation.application.TrustedScoreAnalysisService;
import com.shiyu.ai.education.implementation.domain.AbilityValue;
import com.shiyu.ai.education.implementation.domain.ReviewScheduler;
import com.shiyu.ai.education.implementation.domain.QuestionPurpose;
import com.shiyu.ai.education.implementation.domain.QuestionType;
import com.shiyu.ai.education.implementation.domain.model.AbilityBO;
import com.shiyu.ai.education.implementation.domain.model.QuestionBO;
import com.shiyu.ai.education.implementation.domain.port.repository.AbilityRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.QuestionRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.ReviewTaskRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.knowledge.contract.api.KnowledgePathPort;
import com.shiyu.ai.knowledge.contract.api.KnowledgePointPort;
import com.shiyu.ai.knowledge.contract.api.KnowledgeRelationPort;
import com.shiyu.ai.knowledge.contract.model.KnowledgeResponse;
import com.shiyu.ai.model.contract.api.ChatEngine;
import com.shiyu.ai.model.contract.model.ChatResponse;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import com.shiyu.ai.education.contract.agent.EduFieldKey;

/**
 * 验证教育图节点：练习出题校验与 JSON 解析、讲解缺失/失败、前置检查降级、成绩分析不信任客户端结果、复习排程与能力查询。
 */
@SuppressWarnings("cast")
class EducationAgentNodeTest {

    private static final KnowledgeResponse KNOWLEDGE =
            new KnowledgeResponse(
                    10L,
                    "MATH-ALG",
                    "一元一次方程",
                    "解方程的基本方法",
                    2,
                    "数学",
                    "[]",
                    List.of(),
                    List.of(),
                    List.of());

    @Test
    void practiceNodeCoversValidationDifficultyAndJsonParsing() throws Exception {
        ChatEngine engine = mock(ChatEngine.class);
        QuestionRepository questions = mock(QuestionRepository.class);
        doAnswer(
                        invocation -> {
                            ((QuestionBO) invocation.getArgument(1)).setId(100L);
                            return 1;
                        })
                .when(questions)
                .insert(eq(new TenantId(1L)), any(QuestionBO.class));
        TestPracticeNode node = new TestPracticeNode(engine, 2, questions);

        NodeOutput missing = node.execute(NodeInput.fromMap(Map.of()));
        assertFalse(missing.isSuccess());
        assertEquals("缺少 knowledge 上下文", missing.getMsg());

        when(engine.chat(any()))
                .thenReturn(
                        ChatResponse.builder()
                                .success(true)
                                .content(
                                        "```json\n"
                                            + "{\"type\":\"CHOICE\",\"title\":\"x\",\"options\":[\"A\",\"B\"],\"answer\":\"A\",\"analysis\":\"ok\",\"ability_dimension\":\"apply\"}\n"
                                            + "not-json\n"
                                            + "```")
                                .build());
        NodeOutput result =
                node.execute(
                        NodeInput.fromMap(
                                Map.of(
                                        EduFieldKey.KNOWLEDGE.key(),
                                        KNOWLEDGE,
                                        EduFieldKey.OVERALL_SCORE.key(),
                                        75.0,
                                        "tenantId",
                                        1L,
                                        "userId",
                                        2L)));
        assertTrue(result.isSuccess());
        assertEquals(1, result.getData(EduFieldKey.QUESTION_COUNT.key(), -1));
        assertEquals(1, result.getData(EduFieldKey.PERSISTED_COUNT.key(), -1));
        assertEquals(3, result.getData(EduFieldKey.DIFFICULTY_LEVEL.key(), -1));
        assertTrue(result.getData(EduFieldKey.PRACTICE_DONE.key(), false));
        verify(engine).chat(any());
        // 解析出的练习题已落库：公开练习题，年级取默认值（输入未提供年级）。
        verify(questions)
                .insert(
                        eq(new TenantId(1L)),
                        argThat(
                                q ->
                                        q.getPurpose() == QuestionPurpose.PRACTICE
                                                && q.getType() == QuestionType.CHOICE
                                                && Integer.valueOf(PracticeNode.DEFAULT_GRADE)
                                                        .equals(q.getGrade())
                                                && Integer.valueOf(1).equals(q.getStatus())
                                                && "x".equals(q.getTitle())));

        when(engine.chat(any()))
                .thenReturn(ChatResponse.builder().success(false).errorMessage("down").build());
        NodeOutput failed =
                node.execute(
                        NodeInput.fromMap(
                                Map.of(
                                        EduFieldKey.KNOWLEDGE.key(),
                                        KNOWLEDGE,
                                        EduFieldKey.OVERALL_SCORE.key(),
                                        95.0,
                                        EduFieldKey.PRACTICE_COUNT.key(),
                                        3,
                                        "tenantId",
                                        1L,
                                        "userId",
                                        2L)));
        assertFalse(failed.isSuccess());
        assertEquals("AI 出题失败，请稍后重试", failed.getMsg());
        assertFalse(failed.getMsg().contains("down"));
        assertEquals(0, failed.getData(EduFieldKey.QUESTION_COUNT.key(), -1));
        assertEquals(4, failed.getData(EduFieldKey.DIFFICULTY_LEVEL.key(), -1));

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        node.execute(
                                NodeInput.fromMap(
                                        Map.of(
                                                EduFieldKey.KNOWLEDGE.key(),
                                                KNOWLEDGE,
                                                EduFieldKey.OVERALL_SCORE.key(),
                                                10.0,
                                                "tenantId",
                                                0L,
                                                "userId",
                                                2L))));

        when(engine.chat(any()))
                .thenReturn(
                        ChatResponse.builder()
                                .success(true)
                                .content("{\"type\":\"FILL\",\"title\":\"x\",\"answer\":\"A\"}")
                                .build());
        for (double score : new double[] {10.0, 45.0, 70.0, 90.0}) {
            NodeOutput threshold =
                    node.execute(
                            NodeInput.fromMap(
                                    Map.of(
                                            EduFieldKey.KNOWLEDGE.key(),
                                            new KnowledgeResponse(
                                                    10L,
                                                    score < 40
                                                            ? "MATH"
                                                            : score < 70
                                                                    ? "PHYS"
                                                                    : score < 90 ? "ENG" : "CHN",
                                                    "name",
                                                    null,
                                                    2,
                                                    "subject",
                                                    "[]",
                                                    List.of(),
                                                    List.of(),
                                                    List.of()),
                                            EduFieldKey.OVERALL_SCORE.key(),
                                            score,
                                            "tenantId",
                                            1L,
                                            "userId",
                                            2L)));
            assertTrue(threshold.isSuccess());
            assertEquals(1, threshold.getData(EduFieldKey.QUESTION_COUNT.key(), 0));
        }
        when(engine.chat(any()))
                .thenReturn(
                        ChatResponse.builder()
                                .success(true)
                                .content(
                                        "{\"type\"}\n"
                                                + "{\"type\":\"CHOICE\",\"options\":[A}\n"
                                                + "{\"type\":\"FILL\",\"title\":\"unterminated}\n"
                                                + "not-json")
                                .build());
        NodeOutput malformed =
                node.execute(
                        NodeInput.fromMap(
                                Map.of(
                                        EduFieldKey.KNOWLEDGE.key(),
                                        new KnowledgeResponse(
                                                10L, "XYZ", "name", "", 2, "subject", "[]",
                                                List.of(), List.of(), List.of()),
                                        EduFieldKey.OVERALL_SCORE.key(),
                                        45.0,
                                        "tenantId",
                                        1L,
                                        "userId",
                                        2L)));
        assertTrue(malformed.isSuccess());
        // JSON 解析器会丢弃这三行畸形内容（缺题干、非合法 JSON），不再像旧的手写解析那样产出空字段题目。
        assertEquals(0, malformed.getData(EduFieldKey.QUESTION_COUNT.key(), -1));
        assertEquals(0, malformed.getData(EduFieldKey.PERSISTED_COUNT.key(), -1));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        node.execute(
                                NodeInput.fromMap(
                                        Map.of(
                                                EduFieldKey.KNOWLEDGE.key(),
                                                KNOWLEDGE,
                                                EduFieldKey.OVERALL_SCORE.key(),
                                                45.0,
                                                "tenantId",
                                                1L,
                                                "userId",
                                                0L))));
    }

    @Test
    void practiceNodeUsesSuppliedGradeAndDropsQuestionsThatFailToPersist() throws Exception {
        ChatEngine engine = mock(ChatEngine.class);
        QuestionRepository questions = mock(QuestionRepository.class);
        TestPracticeNode node = new TestPracticeNode(engine, 2, questions);
        when(engine.chat(any()))
                .thenReturn(
                        ChatResponse.builder()
                                .success(true)
                                .content(
                                        "{\"type\":\"CHOICE\",\"title\":\"graded\",\"options\":[\"A\",\"B\"],\"answer\":\"A\"}")
                                .build());

        // 输入提供年级 9 时落库题目年级为 9，不再写死 8 年级。
        NodeOutput graded =
                node.execute(
                        NodeInput.fromMap(
                                Map.of(
                                        EduFieldKey.KNOWLEDGE.key(),
                                        KNOWLEDGE,
                                        EduFieldKey.OVERALL_SCORE.key(),
                                        45.0,
                                        EduFieldKey.GRADE.key(),
                                        9,
                                        "tenantId",
                                        1L,
                                        "userId",
                                        2L)));
        assertTrue(graded.isSuccess());
        assertEquals(1, graded.getData(EduFieldKey.QUESTION_COUNT.key(), -1));
        assertEquals(9, graded.getData(EduFieldKey.GRADE.key(), -1));
        verify(questions)
                .insert(
                        eq(new TenantId(1L)),
                        argThat(q -> Integer.valueOf(9).equals(q.getGrade())));

        // 落库失败的题目被丢弃，不返回给下游，节点仍成功。
        when(questions.insert(eq(new TenantId(1L)), any(QuestionBO.class)))
                .thenThrow(new RuntimeException("db down"));
        NodeOutput dropped =
                node.execute(
                        NodeInput.fromMap(
                                Map.of(
                                        EduFieldKey.KNOWLEDGE.key(),
                                        KNOWLEDGE,
                                        EduFieldKey.OVERALL_SCORE.key(),
                                        45.0,
                                        "tenantId",
                                        1L,
                                        "userId",
                                        2L)));
        assertTrue(dropped.isSuccess());
        assertEquals(0, dropped.getData(EduFieldKey.QUESTION_COUNT.key(), -1));
        assertEquals(0, dropped.getData(EduFieldKey.PERSISTED_COUNT.key(), -1));
    }

    @Test
    void teachNodeCoversMissingSuccessAndFailure() throws Exception {
        ChatEngine engine = mock(ChatEngine.class);
        TestTeachNode node = new TestTeachNode(engine);
        NodeOutput missing = node.execute(NodeInput.fromMap(Map.of()));
        assertFalse(missing.isSuccess());

        AbilityValue ability = new AbilityValue(2L, 10L, 10, 20, 30, 40, 50, 60, null);
        when(engine.chat(any()))
                .thenReturn(ChatResponse.builder().success(true).content("lesson").build());
        NodeOutput success =
                node.execute(
                        NodeInput.fromMap(
                                Map.of(
                                        EduFieldKey.KNOWLEDGE.key(),
                                        KNOWLEDGE,
                                        EduFieldKey.PREREQUISITES.key(),
                                        List.of(KNOWLEDGE),
                                        EduFieldKey.ABILITY.key(),
                                        ability,
                                        "tenantId",
                                        1L,
                                        "userId",
                                        2L)));
        assertTrue(success.isSuccess());
        assertEquals("lesson", success.getData(EduFieldKey.TEACH_CONTENT.key(), null));
        assertTrue(success.getData(EduFieldKey.TEACH_DONE.key(), false));

        when(engine.chat(any()))
                .thenReturn(
                        ChatResponse.builder().success(false).errorMessage("unavailable").build());
        NodeOutput failure =
                node.execute(
                        NodeInput.fromMap(
                                Map.of(EduFieldKey.KNOWLEDGE.key(), KNOWLEDGE, "tenantId", 1L, "userId", 2L)));
        assertFalse(failure.isSuccess());
        assertEquals("LLM 教学调用失败，请稍后重试", failure.getMsg());
        assertFalse(failure.getMsg().contains("unavailable"));
        assertEquals("AI 教学服务暂时不可用，请稍后重试。", failure.getData(EduFieldKey.TEACH_CONTENT.key(), null));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        node.execute(
                                NodeInput.fromMap(
                                        Map.of(
                                                EduFieldKey.KNOWLEDGE.key(),
                                                KNOWLEDGE,
                                                "tenantId",
                                                1L,
                                                "userId",
                                                -1L))));
    }

    @Test
    void prereqNodeReturnsResultsAndDegradesOptionalLookups() throws Exception {
        KnowledgeRelationPort relation = mock(KnowledgeRelationPort.class);
        KnowledgePathPort path = mock(KnowledgePathPort.class);
        AbilityRepository abilities = mock(AbilityRepository.class);
        TestPrereqCheckNode node = new TestPrereqCheckNode(relation, path, abilities);
        ActorContext actor = new ActorContext(new TenantId(1L), new UserId(2L), false);
        when(relation.getPrerequisites(actor, 10L)).thenReturn(List.of(KNOWLEDGE));
        // 已掌握集合来自能力画像：9 号掌握度 80 已掌握，8 号 30 未掌握，7 号无掌握度不算。
        AbilityBO mastered = new AbilityBO();
        mastered.setKnowledgeId(9L);
        mastered.setOverallMastery(80.0);
        AbilityBO weak = new AbilityBO();
        weak.setKnowledgeId(8L);
        weak.setOverallMastery(30.0);
        AbilityBO unscored = new AbilityBO();
        unscored.setKnowledgeId(7L);
        when(abilities.selectByStudent(new TenantId(1L), 2L))
                .thenReturn(List.of(mastered, weak, unscored));
        when(path.findMissingPrerequisites(actor, 10L, java.util.Set.of(9L)))
                .thenReturn(List.of(8L));

        NodeOutput result =
                node.execute(
                        NodeInput.fromMap(
                                Map.of(
                                        EduFieldKey.KNOWLEDGE_ID.key(),
                                        10L,
                                        EduFieldKey.STUDENT_ID.key(),
                                        2L,
                                        "__knowledgeAccessContext",
                                        actor)));
        assertTrue(result.isSuccess());
        assertTrue(result.getData(EduFieldKey.HAS_MISSING_PREREQS.key(), false));
        assertEquals(
                List.of(8L), result.getData(EduFieldKey.MISSING_PREREQUISITE_IDS.key(), List.of()));
        verify(path).findMissingPrerequisites(actor, 10L, java.util.Set.of(9L));

        when(relation.getPrerequisites(any(), eq(10L))).thenThrow(new RuntimeException("relation"));
        when(path.findMissingPrerequisites(any(), eq(10L), any()))
                .thenThrow(new RuntimeException("path"));
        NodeOutput degraded =
                node.execute(
                        NodeInput.fromMap(
                                Map.of(EduFieldKey.KNOWLEDGE_ID.key(), 10L, "__knowledgeAccessContext", actor)));
        assertTrue(degraded.isSuccess());
        assertFalse(degraded.getData(EduFieldKey.HAS_MISSING_PREREQS.key(), true));
        // 能力画像查询抛错时已掌握集合降级为空，前置全按缺失计，节点仍成功。
        doReturn(List.of(KNOWLEDGE)).when(relation).getPrerequisites(actor, 10L);
        when(abilities.selectByStudent(new TenantId(1L), 2L))
                .thenThrow(new RuntimeException("ability"));
        doReturn(List.of(9L)).when(path).findMissingPrerequisites(actor, 10L, java.util.Set.of());
        NodeOutput abilityDegraded =
                node.execute(
                        NodeInput.fromMap(
                                Map.of(
                                        EduFieldKey.KNOWLEDGE_ID.key(),
                                        10L,
                                        EduFieldKey.STUDENT_ID.key(),
                                        2L,
                                        "__knowledgeAccessContext",
                                        actor)));
        assertTrue(abilityDegraded.isSuccess());
        assertEquals(
                List.of(9L),
                abilityDegraded.getData(EduFieldKey.MISSING_PREREQUISITE_IDS.key(), List.of()));
        assertFalse(node.execute(NodeInput.fromMap(Map.of())).isSuccess());
        assertThrows(
                IllegalStateException.class,
                () -> node.execute(NodeInput.fromMap(Map.of(EduFieldKey.KNOWLEDGE_ID.key(), 10L))));
    }

    @Test
    void scoreAnalysisDoesNotTrustMissingOrClientSuppliedResults() throws Exception {
        TrustedScoreAnalysisService analysis = mock(TrustedScoreAnalysisService.class);
        TestScoreAnalysisNode node = new TestScoreAnalysisNode(analysis);
        QuestionBO question = new QuestionBO();
        NodeOutput defaults =
                node.execute(NodeInput.fromMap(Map.of(EduFieldKey.PRACTICE_QUESTIONS.key(), List.of(question))));
        assertFalse(defaults.getData(EduFieldKey.SCORE_ANALYSIS_DONE.key(), true));
        assertFalse(defaults.getData(EduFieldKey.PRACTICE_SCORE.key(), -1.0) >= 0);
        assertFalse(defaults.getData(EduFieldKey.REVIEW_NEEDED.key(), true));

        ActorContext actor = new ActorContext(new TenantId(1L), new UserId(2L), false);
        NodeOutput analyzed =
                node.execute(
                        NodeInput.fromMap(
                                Map.of(
                                        EduFieldKey.PRACTICE_QUESTIONS.key(),
                                        List.of(question),
                                        "answerResults",
                                        List.of(Map.of("correct", true), Map.of("correct", false)),
                                        EduFieldKey.STUDENT_ID.key(),
                                        2L,
                                        EduFieldKey.KNOWLEDGE_ID.key(),
                                        10L,
                                        "__knowledgeAccessContext",
                                        actor)));
        assertFalse(analyzed.getData(EduFieldKey.SCORE_ANALYSIS_DONE.key(), true));
        assertFalse(analyzed.getData(EduFieldKey.PRACTICE_SCORE.key(), -1.0) >= 0);
        verifyNoInteractions(analysis);

        when(analysis.analyze(actor, 71L)).thenReturn(
                new TrustedScoreAnalysisService.Analysis(71L, 0D, 10L, true));
        NodeOutput trusted = node.execute(NodeInput.fromMap(Map.of(
                EduFieldKey.PRACTICE_RECORD_ID.key(), 71L, "answerResults", List.of(Map.of("correct", true)),
                "__knowledgeAccessContext", actor)));
        assertTrue(trusted.getData(EduFieldKey.SCORE_ANALYSIS_DONE.key(), false));
        assertEquals(0D, trusted.getData(EduFieldKey.PRACTICE_SCORE.key(), -1D));
        assertTrue(trusted.getData(EduFieldKey.REVIEW_NEEDED.key(), false));
        verify(analysis).analyze(actor, 71L);
    }

    @Test
    void reviewSchedulePersistsScheduledTasksAndValidatesInputs() throws Exception {
        ReviewTaskRepository repository = mock(ReviewTaskRepository.class);
        TestReviewScheduleNode node =
                new TestReviewScheduleNode(
                        new ReviewScheduler(), repository);
        ActorContext actor = new ActorContext(new TenantId(1L), new UserId(2L), false);
        NodeOutput missing =
                node.execute(NodeInput.fromMap(Map.of("__knowledgeAccessContext", actor)));
        assertFalse(missing.isSuccess());
        NodeOutput output =
                node.execute(
                        NodeInput.fromMap(
                                Map.of(
                                        EduFieldKey.STUDENT_ID.key(),
                                        2L,
                                        EduFieldKey.KNOWLEDGE_ID.key(),
                                        10L,
                                        "__knowledgeAccessContext",
                                        actor)));
        assertTrue(output.isSuccess());
        assertTrue(output.getData(EduFieldKey.REVIEW_COUNT.key(), 0) > 0);
        verify(repository, atLeastOnce()).insert(eq(new TenantId(1L)), any());
        assertThrows(
                IllegalStateException.class,
                () -> node.execute(NodeInput.fromMap(Map.of(EduFieldKey.STUDENT_ID.key(), 2L, "knowledgeId", 10L))));
    }

    @Test
    void abilityQueryRequiresActorAndProjectsKnowledgePrerequisitesAndMastery() throws Exception {
        KnowledgePointPort points = mock(KnowledgePointPort.class);
        KnowledgeRelationPort relations = mock(KnowledgeRelationPort.class);
        AbilityService abilities = mock(AbilityService.class);
        TestAbilityQueryNode node = new TestAbilityQueryNode(points, relations, abilities);
        assertFalse(node.execute(NodeInput.fromMap(Map.of())).isSuccess());
        ActorContext actor = new ActorContext(new TenantId(1L), new UserId(2L), false);
        when(points.getResponse(actor, 10L)).thenReturn(KNOWLEDGE);
        when(relations.getPrerequisites(actor, 10L)).thenReturn(List.of());
        when(abilities.get(actor, 2L, 10L))
                .thenReturn(new AbilityValue(2L, 10L, 100, 100, 100, 100, 100, 100, null));
        NodeOutput output =
                node.execute(
                        NodeInput.fromMap(
                                Map.of(
                                        EduFieldKey.STUDENT_ID.key(),
                                        2L,
                                        EduFieldKey.KNOWLEDGE_ID.key(),
                                        10L,
                                        "__knowledgeAccessContext",
                                        actor)));
        assertTrue(output.isSuccess());
        assertEquals(100.0, output.getData(EduFieldKey.OVERALL_SCORE.key(), 0.0));
        when(abilities.get(actor, 2L, 10L)).thenReturn(null);
        assertEquals(
                0.0,
                node.execute(
                                NodeInput.fromMap(
                                        Map.of(
                                                EduFieldKey.STUDENT_ID.key(),
                                                2L,
                                                EduFieldKey.KNOWLEDGE_ID.key(),
                                                10L,
                                                "__knowledgeAccessContext",
                                                actor)))
                        .getData(EduFieldKey.OVERALL_SCORE.key(), -1.0));
        when(points.getResponse(actor, 10L)).thenReturn(null);
        assertFalse(
                node.execute(
                                NodeInput.fromMap(
                                        Map.of(
                                                EduFieldKey.STUDENT_ID.key(),
                                                2L,
                                                EduFieldKey.KNOWLEDGE_ID.key(),
                                                10L,
                                                "__knowledgeAccessContext",
                                                actor)))
                        .isSuccess());
        assertThrows(
                IllegalStateException.class,
                () -> node.execute(NodeInput.fromMap(Map.of(EduFieldKey.STUDENT_ID.key(), 2L, "knowledgeId", 10L))));
    }

    /**
     * 暴露 doExecute 的练习节点测试子类。
     */
    private static final class TestPracticeNode extends PracticeNode {
        private TestPracticeNode(ChatEngine engine, int count) {
            super(engine, count);
        }

        private TestPracticeNode(ChatEngine engine, int count, QuestionRepository questions) {
            super(engine, questions, count);
        }

        private NodeOutput execute(NodeInput input) throws Exception {
            return super.doExecute(input);
        }
    }

    /**
     * 暴露 doExecute 的讲解节点测试子类。
     */
    private static final class TestTeachNode extends TeachNode {
        private TestTeachNode(ChatEngine engine) {
            super(engine);
        }

        private NodeOutput execute(NodeInput input) throws Exception {
            return super.doExecute(input);
        }
    }

    /**
     * 暴露 doExecute 的前置检查节点测试子类。
     */
    private static final class TestPrereqCheckNode extends PrereqCheckNode {
        private TestPrereqCheckNode(
                KnowledgeRelationPort relation,
                KnowledgePathPort path,
                AbilityRepository abilities) {
            super(relation, path, abilities);
        }

        private NodeOutput execute(NodeInput input) throws Exception {
            return super.doExecute(input);
        }
    }

    /**
     * 暴露 doExecute 的成绩分析节点测试子类。
     */
    private static final class TestScoreAnalysisNode extends ScoreAnalysisNode {
        private TestScoreAnalysisNode(TrustedScoreAnalysisService service) {
            super(service);
        }

        private NodeOutput execute(NodeInput input) throws Exception {
            return super.doExecute(input);
        }
    }

    /**
     * 暴露 doExecute 的复习排程节点测试子类。
     */
    private static final class TestReviewScheduleNode extends ReviewScheduleNode {
        private TestReviewScheduleNode(
                ReviewScheduler scheduler, ReviewTaskRepository repository) {
            super(scheduler, repository);
        }

        private NodeOutput execute(NodeInput input) throws Exception {
            return super.doExecute(input);
        }
    }

    /**
     * 暴露 doExecute 的能力查询节点测试子类。
     */
    private static final class TestAbilityQueryNode extends AbilityQueryNode {
        private TestAbilityQueryNode(
                KnowledgePointPort points,
                KnowledgeRelationPort relations,
                AbilityService abilities) {
            super(points, relations, abilities);
        }

        private NodeOutput execute(NodeInput input) throws Exception {
            return super.doExecute(input);
        }
    }
}
