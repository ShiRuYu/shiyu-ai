package com.shiyu.ai.education.implementation.application.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.RecordType;
import com.shiyu.ai.education.implementation.domain.model.AbilityBO;
import com.shiyu.ai.education.implementation.domain.model.CourseBO;
import com.shiyu.ai.education.implementation.domain.model.CourseChapterBO;
import com.shiyu.ai.education.implementation.domain.model.CourseKnowledgeBO;
import com.shiyu.ai.education.implementation.domain.model.CourseSectionBO;
import com.shiyu.ai.education.implementation.domain.model.StudentBO;
import com.shiyu.ai.education.implementation.domain.model.StudyRecordBO;
import com.shiyu.ai.education.implementation.domain.port.repository.AbilityRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.CourseChapterRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.CourseKnowledgeRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.CourseRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.CourseSectionRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.StudentRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.StudyRecordRepository;
import com.shiyu.ai.education.implementation.web.dto.CourseProgressResponse;
import com.shiyu.ai.education.implementation.web.dto.CourseResponse;
import com.shiyu.ai.education.implementation.web.request.CourseRequest;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;

/**
 * 验证 CourseServiceImpl 按租户读取课程视图、按小节知识点掌握度现算进度、开课幂等落记录，
 * 创建/更新/删除带默认值。
 */
@SuppressWarnings("unchecked")
class CourseServiceImplTest {

    private static final ActorContext ACTOR =
            new ActorContext(new TenantId(9), new UserId(7), false);
    private final CourseRepository repository = mock(CourseRepository.class);
    private final CourseChapterRepository chapters = mock(CourseChapterRepository.class);
    private final CourseSectionRepository sections = mock(CourseSectionRepository.class);
    private final CourseKnowledgeRepository courseKnowledge =
            mock(CourseKnowledgeRepository.class);
    private final AbilityRepository abilities = mock(AbilityRepository.class);
    private final StudentRepository students = mock(StudentRepository.class);
    private final StudyRecordRepository records = mock(StudyRecordRepository.class);
    private final CourseServiceImpl service =
            new CourseServiceImpl(
                    repository, chapters, sections, courseKnowledge, abilities, students, records);

    @Test
    void readsCourseViewsAndProgressWithinTenant() {
        CourseBO course = new CourseBO();
        PageData<CourseBO> page = new PageData<>(List.of(course), 1L);
        when(repository.selectById(ACTOR.tenantId(), 1L)).thenReturn(course);
        when(repository.selectBySubjectCode(ACTOR.tenantId(), "math")).thenReturn(List.of(course));
        when(repository.selectByGrade(ACTOR.tenantId(), 7)).thenReturn(List.of(course));
        when(repository.selectPage(ACTOR.tenantId(), 1, 10)).thenReturn(page);
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            CourseResponse response = mock(CourseResponse.class);
            mapper.when(() -> MapstructUtils.convert(any(CourseBO.class), eq(CourseResponse.class)))
                    .thenReturn(response);
            mapper.when(() -> MapstructUtils.convert(any(List.class), eq(CourseResponse.class)))
                    .thenReturn(List.of(response));
            assertEquals(response, service.getById(ACTOR, 1L));
            assertEquals(1, service.listBySubjectCode(ACTOR, "math").size());
            assertEquals(1, service.listByGrade(ACTOR, 7).size());
            assertEquals(1, service.page(ACTOR, 1, 10).getItems().size());
        }
        CourseProgressResponse noChapters = service.getProgress(ACTOR, 1L, 2L);
        assertEquals(1L, noChapters.courseId());
        assertEquals(0, noChapters.totalSections());
        assertEquals(0.0, noChapters.progress());
    }

    @Test
    void pageClampsOversizedAndNonPositivePagination() {
        PageData<CourseBO> page = new PageData<>(List.of(), 0L);
        when(repository.selectPage(ACTOR.tenantId(), 1, 100)).thenReturn(page);
        when(repository.selectPage(ACTOR.tenantId(), 1, 10)).thenReturn(page);
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(() -> MapstructUtils.convert(any(List.class), eq(CourseResponse.class)))
                    .thenReturn(List.of());
            assertEquals(0, service.page(ACTOR, 0, 10_000).getItems().size());
            assertEquals(0, service.page(ACTOR, -3, 0).getItems().size());
        }
        verify(repository).selectPage(ACTOR.tenantId(), 1, 100);
        verify(repository).selectPage(ACTOR.tenantId(), 1, 10);
    }

    @Test
    void progressCountsSectionsWhoseKnowledgeIsAllMastered() {
        CourseBO course = new CourseBO();
        course.setId(1L);
        course.setName("七年级数学");
        when(repository.selectById(ACTOR.tenantId(), 1L)).thenReturn(course);
        when(chapters.selectByCourseId(ACTOR.tenantId(), 1L))
                .thenReturn(List.of(chapter(10L, 1), chapter(11L, 0)));
        // 102 已停用不计入总数；103 未挂载知识点，计入总数但不计已完成。
        when(sections.selectByChapterIds(ACTOR.tenantId(), List.of(10L)))
                .thenReturn(
                        List.of(
                                section(100L, 1),
                                section(101L, 1),
                                section(102L, 0),
                                section(103L, 1)));
        when(courseKnowledge.selectByCourseId(ACTOR.tenantId(), 1L))
                .thenReturn(
                        List.of(
                                link(100L, 1001L, 1),
                                link(100L, 1002L, 1),
                                link(101L, 1003L, 1),
                                link(101L, 1004L, 0),
                                link(null, 1005L, 1),
                                link(999L, 1006L, 1)));
        // 100 的两个知识点均达 60 线（含恰好 60）；101 的知识点 59 未达线。
        when(abilities.selectByStudent(ACTOR.tenantId(), 2L))
                .thenReturn(
                        List.of(
                                ability(1001L, 80.0),
                                ability(1002L, 60.0),
                                ability(1003L, 59.0),
                                ability(1005L, 100.0)));

        CourseProgressResponse progress = service.getProgress(ACTOR, 1L, 2L);
        assertEquals("七年级数学", progress.courseName());
        assertEquals(1, progress.completedSections());
        assertEquals(3, progress.totalSections());
        assertEquals(33.3, progress.progress());

        CourseProgressResponse missing = service.getProgress(ACTOR, 99L, 2L);
        assertNull(missing.courseName());
        assertEquals(0, missing.completedSections());
        assertEquals(0, missing.totalSections());
        assertEquals(0.0, missing.progress());
    }

    @Test
    void startLearningPersistsOneLearnMarkerIdempotently() {
        CourseBO course = new CourseBO();
        course.setId(1L);
        course.setName("七年级数学");
        when(repository.selectById(ACTOR.tenantId(), 1L)).thenReturn(course);
        StudentBO student = new StudentBO();
        student.setId(2L);
        student.setStatus(1);
        when(students.lockForStudentWrite(ACTOR.tenantId(), 2L)).thenReturn(true);
        when(students.selectById(ACTOR.tenantId(), 2L)).thenReturn(student);
        StudyRecordBO marker = new StudyRecordBO();
        marker.setStudentId(2L);
        marker.setRecordType(RecordType.LEARN);
        marker.setSubmissionKey("course-start:1");
        when(records.selectByStudent(ACTOR.tenantId(), 2L))
                .thenReturn(List.of())
                .thenReturn(List.of(marker));

        CourseResponse response = mock(CourseResponse.class);
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(() -> MapstructUtils.convert(any(CourseBO.class), eq(CourseResponse.class)))
                    .thenReturn(response);
            assertEquals(response, service.startLearning(ACTOR, 1L, 2L));
            assertEquals(response, service.startLearning(ACTOR, 1L, 2L));
        }
        verify(records, times(1))
                .insert(
                        eq(ACTOR.tenantId()),
                        argThat(
                                record ->
                                        record.getRecordType() == RecordType.LEARN
                                                && Long.valueOf(2L).equals(record.getStudentId())
                                                && record.getKnowledgeId() == null
                                                && "course-start:1"
                                                        .equals(record.getSubmissionKey())
                                                && Integer.valueOf(1).equals(record.getStatus())));
    }

    @Test
    void startLearningRejectsMissingCourseOrUnavailableStudent() {
        assertThrows(ServiceException.class, () -> service.startLearning(ACTOR, 99L, 2L));

        CourseBO course = new CourseBO();
        course.setId(1L);
        when(repository.selectById(ACTOR.tenantId(), 1L)).thenReturn(course);
        StudentBO inactive = new StudentBO();
        inactive.setId(3L);
        inactive.setStatus(0);
        when(students.lockForStudentWrite(ACTOR.tenantId(), 3L)).thenReturn(true);
        when(students.selectById(ACTOR.tenantId(), 3L)).thenReturn(inactive);
        assertThrows(ServiceException.class, () -> service.startLearning(ACTOR, 1L, 3L));
        // 学生不存在时锁不到行，同样拒绝。
        assertThrows(ServiceException.class, () -> service.startLearning(ACTOR, 1L, 4L));
        verify(records, never()).insert(any(), any());
    }

    private static CourseChapterBO chapter(Long id, int status) {
        CourseChapterBO chapter = new CourseChapterBO();
        chapter.setId(id);
        chapter.setCourseId(1L);
        chapter.setStatus(status);
        return chapter;
    }

    private static CourseSectionBO section(Long id, int status) {
        CourseSectionBO section = new CourseSectionBO();
        section.setId(id);
        section.setChapterId(10L);
        section.setStatus(status);
        return section;
    }

    private static CourseKnowledgeBO link(Long sectionId, Long knowledgeId, int status) {
        CourseKnowledgeBO link = new CourseKnowledgeBO();
        link.setCourseId(1L);
        link.setSectionId(sectionId);
        link.setKnowledgeId(knowledgeId);
        link.setStatus(status);
        return link;
    }

    private static AbilityBO ability(Long knowledgeId, double mastery) {
        AbilityBO ability = new AbilityBO();
        ability.setKnowledgeId(knowledgeId);
        ability.setOverallMastery(mastery);
        return ability;
    }

    @Test
    void deleteRejectsMissingCourseOrCourseWithLearningHistory() {
        // 课程不存在时删除抛异常。
        assertThrows(ServiceException.class, () -> service.deleteById(ACTOR, 99L));
        CourseBO course = new CourseBO();
        course.setId(1L);
        when(repository.selectById(ACTOR.tenantId(), 1L)).thenReturn(course);
        // 已有学生开课标记（学习历史引用）时拒绝删除，不清理组成也不删课程。
        when(records.existsBySubmissionKey(ACTOR.tenantId(), "course-start:1")).thenReturn(true);
        assertThrows(ServiceException.class, () -> service.deleteById(ACTOR, 1L));
        verify(courseKnowledge, never()).deleteByCourseId(any(), any());
        verify(chapters, never()).deleteByCourseId(any(), any());
        verify(repository, never()).deleteById(any(), any());
    }

    @Test
    void createsUpdatesAndDeletesCoursesWithDefaults() {
        CourseRequest request = new CourseRequest();
        request.setName("Math");
        request.setSubjectCode("math");
        request.setGrade(7);
        when(repository.insert(eq(ACTOR.tenantId()), any(CourseBO.class))).thenReturn(1);
        CourseResponse response = mock(CourseResponse.class);
        try (MockedStatic<MapstructUtils> mapper = mockStatic(MapstructUtils.class)) {
            mapper.when(() -> MapstructUtils.convert(any(CourseBO.class), eq(CourseResponse.class)))
                    .thenReturn(response);
            assertEquals(response, service.create(ACTOR, request));
        }
        CourseBO existing = new CourseBO();
        existing.setId(1L);
        when(repository.selectById(ACTOR.tenantId(), 1L))
                .thenReturn(existing)
                .thenReturn(null)
                .thenReturn(existing);
        request.setId(1L);
        service.update(ACTOR, request);
        assertEquals("Math", existing.getName());
        verify(repository).update(ACTOR.tenantId(), existing);
        // 更新不存在的课程抛异常，不再静默无操作。
        assertThrows(ServiceException.class, () -> service.update(ACTOR, request));
        when(chapters.selectByCourseId(ACTOR.tenantId(), 1L))
                .thenReturn(List.of(chapter(10L, 1), chapter(11L, 0)));
        service.deleteById(ACTOR, 1L);
        // 删除级联清理自有组成：知识点关联、小节、章节，最后删课程本身。
        verify(courseKnowledge).deleteByCourseId(ACTOR.tenantId(), 1L);
        verify(sections).deleteByChapterIds(ACTOR.tenantId(), List.of(10L, 11L));
        verify(chapters).deleteByCourseId(ACTOR.tenantId(), 1L);
        verify(repository).deleteById(ACTOR.tenantId(), 1L);
        assertThrows(NullPointerException.class, () -> service.getById(null, 1L));
    }
}
