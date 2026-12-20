package com.shiyu.ai.education.implementation.application.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.model.ReviewTaskBO;
import com.shiyu.ai.education.implementation.domain.port.repository.ReviewTaskRepository;
import com.shiyu.ai.education.implementation.web.dto.ReviewTaskResponse;
import com.shiyu.ai.education.implementation.web.request.ReviewRequest;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 验证 ReviewServiceImpl 按 actor 租户列举复习任务并创建、更新、完成、删除，
 * 新建/更新写入完成时间，更新/删除不存在的任务抛 ServiceException，
 * 以及同学生同知识点同日期重复新建时返回已存任务不新增。
 */
@SuppressWarnings("unchecked")
class ReviewServiceImplTest {

    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(9), new UserId(7), false);
    private final ReviewTaskRepository repository = mock(ReviewTaskRepository.class);
    private final ReviewServiceImpl service = new ReviewServiceImpl(repository);

    @Test
    void listsTasksWithActorTenant() {
        ReviewTaskBO task = new ReviewTaskBO();
        when(repository.selectById(ACTOR.tenantId(), 1L)).thenReturn(task);
        when(repository.selectTodayTasks(ACTOR.tenantId(), 10L)).thenReturn(List.of(task));
        when(repository.selectByStudentAndStatus(ACTOR.tenantId(), 10L, 0))
                .thenReturn(List.of(task));
        when(repository.selectByStudentAndKnowledge(ACTOR.tenantId(), 10L, 20L))
                .thenReturn(List.of(task));
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            ReviewTaskResponse response = mock(ReviewTaskResponse.class);
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(ReviewTaskBO.class), eq(ReviewTaskResponse.class)))
                    .thenReturn(response);
            mapper.when(() -> MapstructUtils.convert(any(List.class), eq(ReviewTaskResponse.class)))
                    .thenReturn(List.of(response));
            assertEquals(response, service.getById(ACTOR, 1L));
            assertEquals(1, service.listTodayTasks(ACTOR, 10L).size());
            assertEquals(1, service.listByStudentAndStatus(ACTOR, 10L, 0).size());
            assertEquals(1, service.listByStudentAndKnowledge(ACTOR, 10L, 20L).size());
        }
    }

    @Test
    void createsUpdatesCompletesAndDeletesTasks() {
        ReviewRequest request = new ReviewRequest();
        request.setStudentId(10L);
        request.setKnowledgeId(20L);
        when(repository.insert(eq(ACTOR.tenantId()), any(ReviewTaskBO.class))).thenReturn(1);
        ReviewTaskResponse response = mock(ReviewTaskResponse.class);
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(ReviewTaskBO.class), eq(ReviewTaskResponse.class)))
                    .thenReturn(response);
            assertEquals(response, service.create(ACTOR, request));
        }

        ReviewTaskBO task = new ReviewTaskBO();
        task.setId(1L);
        when(repository.selectById(ACTOR.tenantId(), 1L))
                .thenReturn(task)
                .thenReturn(task)
                .thenReturn(null);
        request.setId(1L);
        request.setStatus(1);
        service.update(ACTOR, request);
        verify(repository).update(ACTOR.tenantId(), task);
        service.complete(ACTOR, 1L, 88.0);
        assertEquals(2, task.getStatus());
        assertEquals(88.0, task.getResultScore());
        verify(repository, org.mockito.Mockito.times(2)).update(ACTOR.tenantId(), task);
        service.complete(ACTOR, 1L, 90.0);
        when(repository.selectById(ACTOR.tenantId(), 1L)).thenReturn(task);
        service.delete(ACTOR, 1L);
        verify(repository).deleteById(ACTOR.tenantId(), 1L);

        ReviewRequest explicit = new ReviewRequest();
        explicit.setStudentId(12L);
        explicit.setKnowledgeId(22L);
        explicit.setReviewDate(LocalDate.of(2025, 1, 2));
        explicit.setReviewRound(3);
        explicit.setStatus(2);
        explicit.setResultScore(77.0);
        explicit.setCompletedAt(LocalDateTime.of(2025, 1, 2, 10, 30));
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(ReviewTaskBO.class), eq(ReviewTaskResponse.class)))
                    .thenReturn(mock(ReviewTaskResponse.class));
            service.create(ACTOR, explicit);
            org.mockito.ArgumentCaptor<ReviewTaskBO> captor =
                    org.mockito.ArgumentCaptor.forClass(ReviewTaskBO.class);
            verify(repository, org.mockito.Mockito.times(2))
                    .insert(eq(ACTOR.tenantId()), captor.capture());
            assertEquals(
                    LocalDateTime.of(2025, 1, 2, 10, 30),
                    captor.getAllValues().get(1).getCompletedAt());
        }
        ReviewRequest allFields = new ReviewRequest();
        allFields.setId(1L);
        allFields.setStudentId(13L);
        allFields.setKnowledgeId(23L);
        allFields.setStatus(1);
        allFields.setReviewRound(4);
        allFields.setReviewDate(LocalDate.of(2025, 1, 3));
        allFields.setResultScore(80.0);
        allFields.setCompletedAt(LocalDateTime.of(2025, 1, 3, 11, 0));
        when(repository.selectById(ACTOR.tenantId(), 1L)).thenReturn(task);
        service.update(ACTOR, allFields);
        assertEquals(LocalDateTime.of(2025, 1, 3, 11, 0), task.getCompletedAt());
        verify(repository, org.mockito.Mockito.atLeast(3)).update(ACTOR.tenantId(), task);
        when(repository.selectById(ACTOR.tenantId(), 99L)).thenReturn(null);
        ReviewRequest missing = new ReviewRequest();
        missing.setId(99L);
        ServiceException updateError =
                assertThrows(ServiceException.class, () -> service.update(ACTOR, missing));
        assertEquals("复习任务不存在: 99", updateError.getMessage());
        ServiceException deleteError =
                assertThrows(ServiceException.class, () -> service.delete(ACTOR, 99L));
        assertEquals("复习任务不存在: 99", deleteError.getMessage());
        verify(repository, never()).deleteById(ACTOR.tenantId(), 99L);
    }

    @Test
    void createReturnsExistingTaskWhenSameDayTaskAlreadyExists() {
        ReviewRequest request = new ReviewRequest();
        request.setStudentId(10L);
        request.setKnowledgeId(20L);
        request.setReviewDate(LocalDate.of(2026, 9, 10));
        // 仓储幂等去重命中：不新增行，把已存任务回填到入参并返回 0。
        when(repository.insert(eq(ACTOR.tenantId()), any(ReviewTaskBO.class)))
                .thenAnswer(
                        invocation -> {
                            ReviewTaskBO existing = invocation.getArgument(1);
                            existing.setId(99L);
                            existing.setReviewRound(3);
                            existing.setStatus(2);
                            return 0;
                        });
        ReviewTaskResponse response = mock(ReviewTaskResponse.class);
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(
                            () ->
                                    MapstructUtils.convert(
                                            any(ReviewTaskBO.class), eq(ReviewTaskResponse.class)))
                    .thenReturn(response);
            assertEquals(response, service.create(ACTOR, request));
            org.mockito.ArgumentCaptor<ReviewTaskBO> captor =
                    org.mockito.ArgumentCaptor.forClass(ReviewTaskBO.class);
            verify(repository).insert(eq(ACTOR.tenantId()), captor.capture());
            assertEquals(99L, captor.getValue().getId());
            assertEquals(3, captor.getValue().getReviewRound());
            assertEquals(2, captor.getValue().getStatus());
            verify(repository, never()).update(eq(ACTOR.tenantId()), any(ReviewTaskBO.class));
        }
    }
}
