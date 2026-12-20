package com.shiyu.ai.education.implementation.application.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.application.QuestionService;
import com.shiyu.ai.education.implementation.application.ReviewService;
import com.shiyu.ai.education.implementation.domain.model.AbilityBO;
import com.shiyu.ai.education.implementation.domain.QuestionPurpose;
import com.shiyu.ai.education.implementation.domain.QuestionType;
import com.shiyu.ai.education.implementation.domain.model.QuestionBO;
import com.shiyu.ai.education.implementation.domain.port.repository.AbilityRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.QuestionRepository;
import com.shiyu.ai.education.implementation.web.dto.QuestionResponse;
import com.shiyu.ai.education.implementation.web.dto.ReviewTaskResponse;
import com.shiyu.ai.education.implementation.web.request.QuestionRequest;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 验证题目服务全部读写按租户作用域，推荐服务按薄弱知识点排序题目与复习、无题时返回空。
 */
@SuppressWarnings({"rawtypes", "unchecked"})
class QuestionAndRecommendationServiceTest {
    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(31), new UserId(32), false);

    @Test
    void questionServiceScopesAllReadsAndWritesToTenant() {
        QuestionRepository repository = mock(QuestionRepository.class);
        QuestionServiceImpl service = new QuestionServiceImpl(repository);
        QuestionBO question = new QuestionBO();
        question.setId(9L);
        question.setStatus(1);
        question.setPurpose(QuestionPurpose.PRACTICE);
        QuestionResponse response =
                new QuestionResponse(
                        9L, "q", "CHOICE", "PRACTICE", "math", 5, 2, null, "title", null, "A", null, null, 0L);
        QuestionRequest request = new QuestionRequest();
        request.setId(9L);
        request.setCode("q");
        request.setType("CHOICE");
        request.setSubjectCode("math");
        request.setGrade(5);
        request.setDifficulty(2);
        request.setTitle("title");
        request.setAnswer("A");
        when(repository.selectById(ACTOR.tenantId(), 9L)).thenReturn(question);
        when(repository.selectByCode(ACTOR.tenantId(), "q")).thenReturn(question);
        when(repository.selectBySubjectAndGrade(ACTOR.tenantId(), "math", 5))
                .thenReturn(List.of(question));
        when(repository.selectByDifficulty(ACTOR.tenantId(), 2)).thenReturn(List.of(question));
        when(repository.selectByType(ACTOR.tenantId(), QuestionType.CHOICE)).thenReturn(List.of(question));
        when(repository.selectPage(ACTOR.tenantId(), 1, 10))
                .thenReturn(new PageData<>(List.of(question), 1));
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(QuestionBO.class), eq(QuestionResponse.class)))
                    .thenReturn(response);
            mapper.when(() -> MapstructUtils.convert(any(List.class), eq(QuestionResponse.class)))
                    .thenReturn(List.of(response));
            assertEquals(response, service.getById(ACTOR, 9L));
            assertEquals(response, service.getByCode(ACTOR, "q"));
            assertEquals(1, service.listBySubjectAndGrade(ACTOR, "math", 5).size());
            assertEquals(1, service.listByDifficulty(ACTOR, 2).size());
            assertEquals(1, service.listByType(ACTOR, "CHOICE").size());
            assertEquals(1, service.page(ACTOR, 1, 10).getTotal());
            assertEquals(response, service.create(ACTOR, request));
        }
        when(repository.selectById(ACTOR.tenantId(), 9L))
                .thenReturn(question, null, question);
        request.setStatus(2);
        service.update(ACTOR, request);
        assertThrows(ServiceException.class, () -> service.update(ACTOR, request));
        service.incrementUsedCount(ACTOR, 9L);
        service.deleteById(ACTOR, 9L);
        verify(repository).deleteKnowledgeLinksByQuestionId(ACTOR.tenantId(), 9L);
        verify(repository).insert(eq(ACTOR.tenantId()), any(QuestionBO.class));
        verify(repository).update(eq(ACTOR.tenantId()), any(QuestionBO.class));
        verify(repository).incrementUsedCount(ACTOR.tenantId(), 9L);
        verify(repository).deleteById(ACTOR.tenantId(), 9L);
    }

    @Test
    void rejectsDeletingMissingOrReferencedQuestion() {
        QuestionRepository repository = mock(QuestionRepository.class);
        QuestionServiceImpl service = new QuestionServiceImpl(repository);
        when(repository.selectById(ACTOR.tenantId(), 9L)).thenReturn(null);
        assertThrows(ServiceException.class, () -> service.deleteById(ACTOR, 9L));

        QuestionBO question = new QuestionBO();
        question.setId(10L);
        when(repository.selectById(ACTOR.tenantId(), 10L)).thenReturn(question);
        when(repository.existsReferences(ACTOR.tenantId(), 10L)).thenReturn(true);
        assertThrows(ServiceException.class, () -> service.deleteById(ACTOR, 10L));
        verify(repository, never()).deleteById(any(), any());
        verify(repository, never()).deleteKnowledgeLinksByQuestionId(any(), any());
    }

    @Test
    void recommendationServiceRanksWeakKnowledgeQuestionsAndReviews() {
        AbilityRepository abilities = mock(AbilityRepository.class);
        QuestionService questions = mock(QuestionService.class);
        ReviewService reviews = mock(ReviewService.class);
        RecommendationServiceImpl service =
                new RecommendationServiceImpl(abilities, questions, reviews);
        AbilityBO weak = new AbilityBO();
        weak.setKnowledgeId(101L);
        weak.setOverallMastery(30D);
        AbilityBO medium = new AbilityBO();
        medium.setKnowledgeId(102L);
        medium.setOverallMastery(50D);
        AbilityBO strong = new AbilityBO();
        strong.setKnowledgeId(103L);
        strong.setOverallMastery(80D);
        AbilityBO unknown = new AbilityBO();
        unknown.setKnowledgeId(104L);
        unknown.setOverallMastery(null);
        when(abilities.selectByStudent(ACTOR.tenantId(), 7L))
                .thenReturn(List.of(strong, medium, weak, unknown));
        QuestionResponse easyQuestion =
                new QuestionResponse(
                        1L, "q1", "CHOICE", "PRACTICE", "math", 5, 1, null, "title1", null, "A", null, null, 0L);
        QuestionResponse hardQuestion =
                new QuestionResponse(
                        2L, "q2", "CHOICE", "PRACTICE", "math", 5, 3, null, "title2", null, "A", null, null, 0L);
        // 只有知识点 101 下有题；102 虽是薄弱点但无题，不能拿 101 的题充数。
        when(questions.listByKnowledgeId(ACTOR, 101L))
                .thenReturn(List.of(hardQuestion, easyQuestion));
        when(questions.listByKnowledgeId(ACTOR, 102L)).thenReturn(List.of());
        ReviewTaskResponse review =
                new ReviewTaskResponse(
                        1L, 7L, 101L, "math", 1, "today", 0, "due", null, LocalDateTime.now());
        when(reviews.listTodayTasks(ACTOR, 7L)).thenReturn(List.of(review));

        assertEquals(
                List.of(weak, medium).stream().map(AbilityBO::getKnowledgeId).toList(),
                service.recommendKnowledge(ACTOR, 7L, 5).stream()
                        .map(x -> x.knowledgeId())
                        .toList());
        var recommended = service.recommendQuestions(ACTOR, 7L, 2);
        assertEquals(2, recommended.size());
        // 两道题都真正属于最薄弱的知识点 101，且按难度接近目标难度排序（1 在前，3 在后）。
        assertTrue(recommended.stream().allMatch(r -> r.knowledgeId().equals(101L)));
        assertEquals(List.of(1L, 2L), recommended.stream().map(r -> r.questionId()).toList());
        assertTrue(service.recommendResources(ACTOR, 7L, 5).isEmpty());
        assertEquals(1, service.recommendReviewTasks(ACTOR, 7L, 5).size());
        assertEquals(2, service.getWeakKnowledgeIds(ACTOR, 7L).size());
        assertEquals(2, service.hybridRecommend(ACTOR, 7L, "keep going").knowledgeTop().size());
        verify(abilities, atLeastOnce()).selectByStudent(ACTOR.tenantId(), 7L);
    }

    @Test
    void recommendQuestionsReturnsEmptyWhenWeakPointHasNoQuestions() {
        AbilityRepository abilities = mock(AbilityRepository.class);
        QuestionService questions = mock(QuestionService.class);
        ReviewService reviews = mock(ReviewService.class);
        RecommendationServiceImpl service =
                new RecommendationServiceImpl(abilities, questions, reviews);
        AbilityBO weak = new AbilityBO();
        weak.setKnowledgeId(101L);
        weak.setOverallMastery(30D);
        when(abilities.selectByStudent(ACTOR.tenantId(), 7L)).thenReturn(List.of(weak));
        when(questions.listByKnowledgeId(ACTOR, 101L)).thenReturn(List.of());
        // 薄弱知识点下无题时返回空，而不是拿别的知识点题充数。
        assertTrue(service.recommendQuestions(ACTOR, 7L, 5).isEmpty());
        verify(questions, never()).listByDifficulty(any(), anyInt());
    }
}
