package com.shiyu.ai.education.implementation.application.impl;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.*;
import com.shiyu.ai.education.implementation.domain.port.repository.*;
import com.shiyu.ai.education.implementation.web.dto.*;
import com.shiyu.ai.education.implementation.web.request.*;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.time.LocalDate;
import java.util.List;

/**
 * 验证学科、错题、学习计划、教材资源与考试服务的租户作用域 CRUD 与默认值分支。
 */
@SuppressWarnings({"rawtypes", "unchecked"})
class BasicEducationCrudServiceTest {
    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(41), new UserId(42), false);

    @Test
    void subjectServiceCoversTenantReadsWritesAndMissingUpdate() {
        SubjectRepository repo = mock(SubjectRepository.class);
        SubjectBO bo = new SubjectBO();
        bo.setId(1L);
        when(repo.selectById(ACTOR.tenantId(), 1L)).thenReturn(bo, bo, null, bo);
        when(repo.selectByCode(ACTOR.tenantId(), "math")).thenReturn(bo);
        when(repo.selectByGradeLevel(ACTOR.tenantId(), "5")).thenReturn(List.of(bo));
        when(repo.selectPage(ACTOR.tenantId(), 1, 10)).thenReturn(new PageData<>(List.of(bo), 1));
        when(repo.selectAll(ACTOR.tenantId())).thenReturn(List.of(bo));
        SubjectServiceImpl service = new SubjectServiceImpl(repo);
        SubjectRequest request = new SubjectRequest();
        request.setId(1L);
        request.setCode("math");
        request.setName("Math");
        request.setGradeLevel("5");
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(SubjectBO.class), eq(SubjectResponse.class)))
                    .thenReturn(null);
            mapper.when(() -> MapstructUtils.convert(any(List.class), eq(SubjectResponse.class)))
                    .thenReturn(List.of());
            assertNull(service.getById(ACTOR, 1L));
            assertNull(service.getByCode(ACTOR, "math"));
            assertTrue(service.listByGradeLevel(ACTOR, "5").isEmpty());
            assertEquals(1, service.page(ACTOR, 1, 10).getTotal());
            assertNull(service.create(ACTOR, request));
            service.update(ACTOR, request);
            assertThrows(ServiceException.class, () -> service.update(ACTOR, request));
            service.deleteById(ACTOR, 1L);
            verify(repo).insert(eq(ACTOR.tenantId()), any());
            verify(repo).update(eq(ACTOR.tenantId()), any());
            verify(repo).deleteById(ACTOR.tenantId(), 1L);
            assertThrows(NullPointerException.class, () -> service.getById(null, 1L));
        }
    }

    @Test
    void wrongQuestionServiceCoversQueriesAndDefaultValues() {
        WrongQuestionRepository repo = mock(WrongQuestionRepository.class);
        WrongQuestionBO bo = new WrongQuestionBO();
        bo.setId(2L);
        when(repo.selectById(ACTOR.tenantId(), 2L)).thenReturn(bo, bo, null, bo, null);
        when(repo.selectByStudentId(ACTOR.tenantId(), 7L)).thenReturn(List.of(bo));
        when(repo.selectByStudentAndQuestion(ACTOR.tenantId(), 7L, 9L)).thenReturn(bo);
        WrongQuestionServiceImpl service = new WrongQuestionServiceImpl(repo);
        WrongQuestionRequest req = new WrongQuestionRequest();
        req.setId(2L);
        req.setStudentId(7L);
        req.setQuestionId(9L);
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(WrongQuestionBO.class),
                                            eq(WrongQuestionResponse.class)))
                    .thenReturn(null);
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(List.class), eq(WrongQuestionResponse.class)))
                    .thenReturn(List.of());
            assertNull(service.getById(ACTOR, 2L));
            assertTrue(service.listByStudentId(ACTOR, 7L).isEmpty());
            assertNull(service.getByStudentAndQuestion(ACTOR, 7L, 9L));
            assertNull(service.create(ACTOR, req));
            service.update(ACTOR, req);
            // 更新不存在的错题记录抛异常，不再静默无操作。
            assertThrows(ServiceException.class, () -> service.update(ACTOR, req));
            service.deleteById(ACTOR, 2L);
            // 删除不存在的错题记录同样抛异常。
            assertThrows(ServiceException.class, () -> service.deleteById(ACTOR, 2L));
            verify(repo).deleteById(ACTOR.tenantId(), 2L);
            org.mockito.ArgumentCaptor<WrongQuestionBO> inserted =
                    org.mockito.ArgumentCaptor.forClass(WrongQuestionBO.class);
            verify(repo).insert(eq(ACTOR.tenantId()), inserted.capture());
            // 新登记连续答对次数默认 0，状态默认待攻克（1），不是已攻克（0）。
            assertEquals(0, inserted.getValue().getCorrectTimes());
            assertEquals(WrongQuestionBO.STATUS_PENDING, inserted.getValue().getStatus());
            verify(repo).update(eq(ACTOR.tenantId()), any());
        }
    }

    @Test
    void wrongQuestionServiceNormalizesConsecutiveCorrectTimesAndDerivedStatus() {
        WrongQuestionRepository repo = mock(WrongQuestionRepository.class);
        WrongQuestionBO existing = new WrongQuestionBO();
        existing.setId(2L);
        existing.setCorrectTimes(1);
        existing.setStatus(WrongQuestionBO.STATUS_PENDING);
        when(repo.selectById(ACTOR.tenantId(), 2L)).thenReturn(existing);
        WrongQuestionServiceImpl service = new WrongQuestionServiceImpl(repo);
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(WrongQuestionBO.class),
                                            eq(WrongQuestionResponse.class)))
                    .thenReturn(null);
            // 超上限的累计式入参钳制到连续上限 2，状态推导为已攻克，传入状态不采纳。
            WrongQuestionRequest overLimit = new WrongQuestionRequest();
            overLimit.setStudentId(7L);
            overLimit.setQuestionId(9L);
            overLimit.setCorrectTimes(5);
            overLimit.setStatus(WrongQuestionBO.STATUS_PENDING);
            service.create(ACTOR, overLimit);
            // 负数钳制到 0，状态推导为待攻克。
            WrongQuestionRequest negative = new WrongQuestionRequest();
            negative.setStudentId(7L);
            negative.setQuestionId(10L);
            negative.setCorrectTimes(-3);
            negative.setStatus(WrongQuestionBO.STATUS_MASTERED);
            service.create(ACTOR, negative);
            org.mockito.ArgumentCaptor<WrongQuestionBO> inserted =
                    org.mockito.ArgumentCaptor.forClass(WrongQuestionBO.class);
            verify(repo, times(2)).insert(eq(ACTOR.tenantId()), inserted.capture());
            assertEquals(
                    WrongQuestionBO.MASTERED_CORRECT_TIMES,
                    inserted.getAllValues().get(0).getCorrectTimes());
            assertEquals(
                    WrongQuestionBO.STATUS_MASTERED, inserted.getAllValues().get(0).getStatus());
            assertEquals(0, inserted.getAllValues().get(1).getCorrectTimes());
            assertEquals(
                    WrongQuestionBO.STATUS_PENDING, inserted.getAllValues().get(1).getStatus());
            // 更新时次数为空按 0（等同答错清零口径），状态推导为待攻克，传入状态不采纳。
            WrongQuestionRequest cleared = new WrongQuestionRequest();
            cleared.setId(2L);
            cleared.setStudentId(7L);
            cleared.setQuestionId(9L);
            cleared.setCorrectTimes(null);
            cleared.setStatus(WrongQuestionBO.STATUS_MASTERED);
            service.update(ACTOR, cleared);
            assertEquals(0, existing.getCorrectTimes());
            assertEquals(WrongQuestionBO.STATUS_PENDING, existing.getStatus());
            // 更新到连续答对 2 次推导为已攻克。
            WrongQuestionRequest mastered = new WrongQuestionRequest();
            mastered.setId(2L);
            mastered.setStudentId(7L);
            mastered.setQuestionId(9L);
            mastered.setCorrectTimes(2);
            service.update(ACTOR, mastered);
            assertEquals(2, existing.getCorrectTimes());
            assertEquals(WrongQuestionBO.STATUS_MASTERED, existing.getStatus());
            verify(repo, times(2)).update(eq(ACTOR.tenantId()), eq(existing));
        }
    }

    @Test
    void studyPlanServiceCoversLifecycleAndTodayTasks() {
        StudyPlanRepository plans = mock(StudyPlanRepository.class);
        StudyPlanItemRepository items = mock(StudyPlanItemRepository.class);
        StudyPlanBO plan = new StudyPlanBO();
        plan.setId(3L);
        plan.setStudentId(7L);
        when(plans.selectById(ACTOR.tenantId(), 3L)).thenReturn(plan, plan, null, plan);
        when(plans.selectByStudentId(ACTOR.tenantId(), 7L))
                .thenReturn(List.of(), List.of(), List.of(plan));
        when(plans.selectActiveByStudent(ACTOR.tenantId(), 7L)).thenReturn(List.of(plan));
        StudyPlanItemBO item = new StudyPlanItemBO();
        item.setId(4L);
        item.setKnowledgeId(5L);
        item.setPlanDate(LocalDate.now());
        item.setStatus(1);
        item.setOrderNo(2);
        item.setStatusDesc("todo");
        when(items.selectTodayItems(ACTOR.tenantId(), List.of(3L))).thenReturn(List.of(item));
        StudyPlanServiceImpl service = new StudyPlanServiceImpl(plans, items);
        StudyPlanRequest req = new StudyPlanRequest();
        req.setId(3L);
        req.setStudentId(7L);
        req.setName("plan");
        req.setStatus("2");
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(StudyPlanBO.class), eq(StudyPlanResponse.class)))
                    .thenReturn(null);
            mapper.when(() -> MapstructUtils.convert(any(List.class), eq(StudyPlanResponse.class)))
                    .thenReturn(List.of());
            assertNull(service.getById(ACTOR, 3L));
            assertTrue(service.listByStudentId(ACTOR, 7L).isEmpty());
            assertTrue(service.listActiveByStudent(ACTOR, 7L).isEmpty());
            assertNull(service.create(ACTOR, req));
            service.update(ACTOR, req);
            assertThrows(ServiceException.class, () -> service.update(ACTOR, req));
            service.deleteById(ACTOR, 3L);
            verify(items).deleteByPlanId(ACTOR.tenantId(), 3L);
            assertTrue(service.getTodayTasks(ACTOR, 7L).isEmpty());
            assertEquals(1, service.getTodayTasks(ACTOR, 7L).size());
            verify(plans).insert(eq(ACTOR.tenantId()), any());
            verify(plans).update(eq(ACTOR.tenantId()), any());
        }
    }

    @Test
    void textbookResourceAndExamServicesCoverCrudBranches() {
        TextbookRepository textbooks = mock(TextbookRepository.class);
        TextbookBO tb = new TextbookBO();
        tb.setId(5L);
        when(textbooks.selectById(ACTOR.tenantId(), 5L)).thenReturn(tb, tb, null, tb);
        KnowledgeTextbookRepository textbookLinks = mock(KnowledgeTextbookRepository.class);
        when(textbooks.selectPage(ACTOR.tenantId(), 1, 10))
                .thenReturn(new PageData<>(List.of(tb), 1));
        when(textbooks.selectBySubjectAndGrade(ACTOR.tenantId(), "m", 5)).thenReturn(List.of(tb));
        when(textbooks.selectAll(ACTOR.tenantId())).thenReturn(List.of(tb));
        TextbookRequest tr = new TextbookRequest();
        tr.setId(5L);
        tr.setName("book");
        tr.setSubjectCode("m");
        tr.setGrade(5);
        tr.setPublisher("pub");
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(TextbookBO.class), eq(TextbookResponse.class)))
                    .thenReturn(null);
            mapper.when(() -> MapstructUtils.convert(any(List.class), eq(TextbookResponse.class)))
                    .thenReturn(List.of());
            TextbookServiceImpl service = new TextbookServiceImpl(textbooks, textbookLinks);
            assertNull(service.getById(ACTOR, 5L));
            assertEquals(1, service.page(ACTOR, 1, 10).getTotal());
            assertTrue(service.listBySubjectAndGrade(ACTOR, "m", 5).isEmpty());
            assertTrue(service.listAll(ACTOR).isEmpty());
            assertNull(service.create(ACTOR, tr));
            service.update(ACTOR, tr);
            assertThrows(ServiceException.class, () -> service.update(ACTOR, tr));
            service.deleteById(ACTOR, 5L);
            verify(textbookLinks).deleteByTextbookId(ACTOR.tenantId(), 5L);
            verify(textbooks).insert(eq(ACTOR.tenantId()), any());
        }

        ResourceRepository resources = mock(ResourceRepository.class);
        ResourceBO resource = new ResourceBO();
        resource.setId(6L);
        when(resources.selectById(ACTOR.tenantId(), 6L))
                .thenReturn(resource, resource, null, resource);
        when(resources.selectBySubjectCode(ACTOR.tenantId(), "m")).thenReturn(List.of(resource));
        when(resources.selectByType(ACTOR.tenantId(), "video")).thenReturn(List.of(resource));
        when(resources.selectPage(ACTOR.tenantId(), 1, 10))
                .thenReturn(new PageData<>(List.of(resource), 1));
        when(resources.selectAll(ACTOR.tenantId())).thenReturn(List.of(resource));
        ResourceRequest rr = new ResourceRequest();
        rr.setId(6L);
        rr.setName("r");
        rr.setType("video");
        rr.setUrl("u");
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(ResourceBO.class), eq(ResourceResponse.class)))
                    .thenReturn(null);
            mapper.when(() -> MapstructUtils.convert(any(List.class), eq(ResourceResponse.class)))
                    .thenReturn(List.of());
            ResourceServiceImpl service = new ResourceServiceImpl(resources);
            assertNull(service.getById(ACTOR, 6L));
            assertTrue(service.listBySubjectCode(ACTOR, "m").isEmpty());
            assertTrue(service.listByType(ACTOR, "video").isEmpty());
            assertEquals(1, service.page(ACTOR, 1, 10).getTotal());
            assertTrue(service.listAll(ACTOR).isEmpty());
            assertNull(service.create(ACTOR, rr));
            service.update(ACTOR, rr);
            assertThrows(ServiceException.class, () -> service.update(ACTOR, rr));
            service.deleteById(ACTOR, 6L);
            verify(resources).deleteKnowledgeLinksByResourceId(ACTOR.tenantId(), 6L);
            verify(resources).insert(eq(ACTOR.tenantId()), any());
        }

        ExamRepository exams = mock(ExamRepository.class);
        ExamBO exam = new ExamBO();
        exam.setId(8L);
        exam.setStatus(0);
        when(exams.selectById(ACTOR.tenantId(), 8L)).thenReturn(exam, exam, null, exam);
        when(exams.selectBySubjectCode(ACTOR.tenantId(), "m")).thenReturn(List.of(exam));
        when(exams.selectByTeacherId(ACTOR.tenantId(), 9L)).thenReturn(List.of(exam));
        when(exams.selectPage(ACTOR.tenantId(), 1, 10))
                .thenReturn(new PageData<>(List.of(exam), 1));
        ExamRequest er = new ExamRequest();
        er.setId(8L);
        er.setName("e");
        er.setType("quiz");
        er.setSubjectCode("m");
        er.setGrade(5);
        er.setDurationMin(30);
        er.setTotalScore(100);
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(() -> MapstructUtils.convert(any(ExamBO.class), eq(ExamResponse.class)))
                    .thenReturn(null);
            mapper.when(() -> MapstructUtils.convert(any(List.class), eq(ExamResponse.class)))
                    .thenReturn(List.of());
            ExamTakingRepository examTaking = mock(ExamTakingRepository.class);
            ExamServiceImpl service = new ExamServiceImpl(exams, examTaking);
            assertNull(service.getById(ACTOR, 8L));
            assertTrue(service.listBySubjectCode(ACTOR, "m").isEmpty());
            assertTrue(service.listByTeacherId(ACTOR, 9L).isEmpty());
            assertEquals(1, service.page(ACTOR, 1, 10).getTotal());
            assertNull(service.create(ACTOR, er));
            service.update(ACTOR, er);
            assertThrows(ServiceException.class, () -> service.update(ACTOR, er));
            service.deleteById(ACTOR, 8L);
            verify(examTaking).deleteComposition(ACTOR.tenantId(), 8L);
            verify(exams).insert(eq(ACTOR.tenantId()), any());
        }
    }

    @Test
    void referencedSubjectTextbookAndExamWithAttemptsRejectDeletion() {
        SubjectRepository subjects = mock(SubjectRepository.class);
        SubjectBO subject = new SubjectBO();
        subject.setId(1L);
        subject.setCode("math");
        when(subjects.selectById(ACTOR.tenantId(), 1L)).thenReturn(subject);
        when(subjects.existsReferencesByCode(ACTOR.tenantId(), "math")).thenReturn(true);
        assertThrows(
                ServiceException.class,
                () -> new SubjectServiceImpl(subjects).deleteById(ACTOR, 1L));
        verify(subjects, never()).deleteById(any(), any());

        TextbookRepository textbooks = mock(TextbookRepository.class);
        TextbookBO textbook = new TextbookBO();
        textbook.setId(5L);
        when(textbooks.selectById(ACTOR.tenantId(), 5L)).thenReturn(textbook);
        when(textbooks.existsReferences(ACTOR.tenantId(), 5L)).thenReturn(true);
        KnowledgeTextbookRepository links = mock(KnowledgeTextbookRepository.class);
        assertThrows(
                ServiceException.class,
                () -> new TextbookServiceImpl(textbooks, links).deleteById(ACTOR, 5L));
        verify(textbooks, never()).deleteById(any(), any());
        verify(links, never()).deleteByTextbookId(any(), any());

        ExamRepository exams = mock(ExamRepository.class);
        ExamBO exam = new ExamBO();
        exam.setId(8L);
        exam.setStatus(0);
        when(exams.selectById(ACTOR.tenantId(), 8L)).thenReturn(exam);
        ExamTakingRepository examTaking = mock(ExamTakingRepository.class);
        when(examTaking.existsAttemptByExamId(ACTOR.tenantId(), 8L)).thenReturn(true);
        assertThrows(
                ServiceException.class,
                () -> new ExamServiceImpl(exams, examTaking).deleteById(ACTOR, 8L));
        verify(exams, never()).deleteById(any(), any());
        verify(examTaking, never()).deleteComposition(any(), any());
    }
}
