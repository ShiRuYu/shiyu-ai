package com.shiyu.ai.education.implementation.application;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.education.implementation.domain.model.StudentBO;
import com.shiyu.ai.education.implementation.domain.port.repository.StudentRepository;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;

/**
 * 验证学生数据访问守卫的绑定规则：本人/家长/admin/super/平台管理员放行，
 * 他人与不存在的学生拒绝。
 */
class StudentAccessGuardTest {

    private static final TenantId TENANT = new TenantId(1L);
    private static final long STUDENT_ID = 100L;

    private final StudentRepository students = mock(StudentRepository.class);
    private final StudentAccessGuard guard = new StudentAccessGuard(students);

    @Test
    void allowsStudentThemselves() {
        when(students.selectById(TENANT, STUDENT_ID)).thenReturn(student(10L, 20L));

        assertDoesNotThrow(() -> guard.requireAccess(actor("user", 10L, false), STUDENT_ID));
    }

    @Test
    void allowsParent() {
        when(students.selectById(TENANT, STUDENT_ID)).thenReturn(student(10L, 20L));

        assertDoesNotThrow(() -> guard.requireAccess(actor("user", 20L, false), STUDENT_ID));
    }

    @Test
    void allowsAdminAndSuperWithoutLookup() {
        assertDoesNotThrow(() -> guard.requireAccess(actor("admin", 99L, false), STUDENT_ID));
        assertDoesNotThrow(() -> guard.requireAccess(actor("super", 99L, false), STUDENT_ID));

        verifyNoInteractions(students);
    }

    @Test
    void allowsPlatformAdminWithoutLookup() {
        assertDoesNotThrow(() -> guard.requireAccess(actor("user", 99L, true), STUDENT_ID));

        verifyNoInteractions(students);
    }

    @Test
    void rejectsUnrelatedUser() {
        when(students.selectById(TENANT, STUDENT_ID)).thenReturn(student(10L, 20L));

        assertThrows(
                ServiceException.class,
                () -> guard.requireAccess(actor("user", 30L, false), STUDENT_ID));
    }

    @Test
    void rejectsMissingStudent() {
        when(students.selectById(TENANT, STUDENT_ID)).thenReturn(null);

        assertThrows(
                ServiceException.class,
                () -> guard.requireAccess(actor("user", 10L, false), STUDENT_ID));
    }

    @Test
    void rejectsNullStudentId() {
        assertThrows(
                ServiceException.class,
                () -> guard.requireAccess(actor("user", 10L, false), null));

        verifyNoInteractions(students);
    }

    private static ActorContext actor(String roleCode, long userId, boolean platformAdmin) {
        return new ActorContext(
                TENANT, new UserId(userId), null, roleCode, TENANT, null, platformAdmin);
    }

    private static StudentBO student(Long userId, Long parentId) {
        StudentBO student = new StudentBO();
        student.setId(STUDENT_ID);
        student.setUserId(userId);
        student.setParentId(parentId);
        return student;
    }
}
