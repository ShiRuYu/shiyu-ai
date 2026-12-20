package com.shiyu.ai.education.implementation.web.controller;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.education.implementation.application.RecommendationService;
import com.shiyu.ai.education.implementation.application.ReviewService;
import com.shiyu.ai.education.implementation.application.StudentAccessGuard;
import com.shiyu.ai.education.implementation.domain.model.StudentBO;
import com.shiyu.ai.education.implementation.domain.port.repository.StudentRepository;
import com.shiyu.ai.education.implementation.web.dto.CompleteReviewRequest;
import com.shiyu.ai.education.implementation.web.request.ReviewRequest;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.model.contract.api.ChatEngine;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;

/**
 * 验证控制器入口的 studentId 绑定校验：查询参数与请求体中的他人 studentId
 * 在到达服务层之前被拒绝，家长代查放行。
 */
class StudentIdBindingControllerTest {

    private static final TenantId TENANT = new TenantId(1L);
    private static final long STUDENT_ID = 100L;

    private final StudentRepository students = mock(StudentRepository.class);
    private final StudentAccessGuard guard = new StudentAccessGuard(students);
    private final RecommendationService recommendations = mock(RecommendationService.class);
    private final ChatEngine chatEngine = mock(ChatEngine.class);
    private final ReviewService reviews = mock(ReviewService.class);

    @Test
    void queryEntryRejectsOtherStudentsId() {
        when(students.selectById(TENANT, STUDENT_ID)).thenReturn(student(10L, 20L));
        RecommendationController controller =
                new RecommendationController(recommendations, chatEngine, guard);

        try (MockedStatic<ActorContextHttpAdapter> context = loginAs(30L)) {
            assertThrows(
                    ServiceException.class,
                    () -> controller.recommendKnowledge(STUDENT_ID, 5));
        }

        verifyNoInteractions(recommendations, chatEngine);
    }

    @Test
    void bodyEntriesRejectOtherStudentsId() {
        when(students.selectById(TENANT, STUDENT_ID)).thenReturn(student(10L, 20L));
        ReviewController controller = new ReviewController(reviews, guard);
        ReviewRequest create = new ReviewRequest();
        create.setStudentId(STUDENT_ID);

        try (MockedStatic<ActorContextHttpAdapter> context = loginAs(30L)) {
            assertThrows(ServiceException.class, () -> controller.create(create));
            assertThrows(
                    ServiceException.class,
                    () -> controller.complete(9L, new CompleteReviewRequest(STUDENT_ID, 80.0)));
        }

        verifyNoInteractions(reviews);
    }

    @Test
    void parentPassesQueryEntry() {
        when(students.selectById(TENANT, STUDENT_ID)).thenReturn(student(10L, 20L));
        RecommendationController controller =
                new RecommendationController(recommendations, chatEngine, guard);
        ActorContext parent = actor(20L);
        when(recommendations.recommendKnowledge(parent, STUDENT_ID, 5)).thenReturn(List.of());

        try (MockedStatic<ActorContextHttpAdapter> context = loginAs(20L)) {
            assertDoesNotThrow(() -> controller.recommendKnowledge(STUDENT_ID, 5));
        }

        verify(recommendations).recommendKnowledge(parent, STUDENT_ID, 5);
    }

    private static MockedStatic<ActorContextHttpAdapter> loginAs(long userId) {
        MockedStatic<ActorContextHttpAdapter> context =
                mockStatic(ActorContextHttpAdapter.class);
        context.when(ActorContextHttpAdapter::currentActor).thenReturn(actor(userId));
        return context;
    }

    private static ActorContext actor(long userId) {
        return new ActorContext(
                TENANT, new UserId(userId), null, "user", TENANT, null, false);
    }

    private static StudentBO student(Long userId, Long parentId) {
        StudentBO student = new StudentBO();
        student.setId(STUDENT_ID);
        student.setUserId(userId);
        student.setParentId(parentId);
        return student;
    }
}
