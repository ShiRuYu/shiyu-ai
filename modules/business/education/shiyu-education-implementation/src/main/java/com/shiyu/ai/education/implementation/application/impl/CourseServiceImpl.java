package com.shiyu.ai.education.implementation.application.impl;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.application.CourseService;
import com.shiyu.ai.education.implementation.domain.RecordType;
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

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 课程档案的查询、分页、新增、更新与删除，以及按小节知识点掌握度现算的学习进度与开课标记落库。
 * <p>所有方法要求 actor 非空并以其租户标识限定范围；更新或删除不存在的课程时抛异常，
 * 删除时级联清理自有组成（章节、小节、知识点关联），已有学生开课记录时拒绝删除。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseServiceImpl implements CourseService {

    /** 综合掌握度达到该值视为已掌握，与薄弱判定线（低于 60 为薄弱）互补。 */
    private static final double MASTERED_THRESHOLD = 60.0;

    /** 开课标记记录的幂等键前缀，后接课程主键，写入学习记录 submissionKey。 */
    private static final String COURSE_START_KEY_PREFIX = "course-start:";

    /**
     * 课程仓储，按租户与主键、学科编码、年级读写课程并分页。
     */
    private final CourseRepository courseRepository;

    /** 课程章节仓储，供进度统计取课程目录一级、删除课程时级联清理章节。 */
    private final CourseChapterRepository courseChapterRepository;

    /** 课程小节仓储，供进度统计取总小节数、删除课程时级联清理小节。 */
    private final CourseSectionRepository courseSectionRepository;

    /** 课程与知识点关联仓储，供进度统计把小节映射到其知识点、删除课程时级联清理关联。 */
    private final CourseKnowledgeRepository courseKnowledgeRepository;

    /** 能力分仓储，供进度统计判定知识点是否已掌握。 */
    private final AbilityRepository abilityRepository;

    /** 学生仓储，供开课时校验学生可用并锁定学生行串行化写入。 */
    private final StudentRepository studentRepository;

    /** 学习记录仓储，供开课标记的幂等判重与落库、删除课程前核查开课历史引用。 */
    private final StudyRecordRepository studyRecordRepository;

    /**
     * 按主键取单个课程。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param id 课程主键
     * @return 课程响应；不存在时为 null
     */
    @Override
    public CourseResponse getById(ActorContext actor, Long id) {
        CourseBO bo = courseRepository.selectById(requireActor(actor).tenantId(), id);
        return MapstructUtils.convert(bo, CourseResponse.class);
    }

    /**
     * 列出某学科编码下的全部课程。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param subjectCode 学科编码，精确匹配
     * @return 该学科的课程响应列表
     */
    @Override
    public List<CourseResponse> listBySubjectCode(ActorContext actor, String subjectCode) {
        List<CourseBO> boList =
                courseRepository.selectBySubjectCode(requireActor(actor).tenantId(), subjectCode);
        return MapstructUtils.convert(boList, CourseResponse.class);
    }

    /**
     * 列出某年级的全部课程。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param grade 年级值，精确匹配
     * @return 该年级的课程响应列表
     */
    @Override
    public List<CourseResponse> listByGrade(ActorContext actor, Integer grade) {
        List<CourseBO> boList =
                courseRepository.selectByGrade(requireActor(actor).tenantId(), grade);
        return MapstructUtils.convert(boList, CourseResponse.class);
    }

    /**
     * 分页列出本租户课程。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param pageNum 页码，原样传给仓储
     * @param pageSize 每页条数，原样传给仓储
     * @return 本页课程响应与总条数
     */
    @Override
    public PageData<CourseResponse> page(ActorContext actor, int pageNum, int pageSize) {
        PageData<CourseBO> boPage =
                courseRepository.selectPage(requireActor(actor).tenantId(), PageQuery.normalizePageNum(pageNum),
                        PageQuery.normalizePageSize(pageSize));
        List<CourseResponse> items =
                MapstructUtils.convert(boPage.getItems(), CourseResponse.class);
        return new PageData<>(items, boPage.getTotal());
    }

    /**
     * 现算某学生某课程的学习进度。
     * <p>总小节数为状态为 1 的章节下状态为 1 的小节数；小节挂载了状态为 1 的知识点且
     * 这些知识点的综合掌握度全部达到 60 时计为已完成，未挂载知识点的小节不计已完成。
     * 进度为已完成占总小节的百分比（0-100，一位小数），无小节时为 0；
     * 课程不存在时课程名为空、各项为 0。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定查询范围
     * @param courseId 课程主键
     * @param studentId 学生主键，取其能力画像判定掌握
     * @return 课程名、已完成/总小节数与百分比进度
     */
    @Override
    public CourseProgressResponse getProgress(ActorContext actor, Long courseId, Long studentId) {
        actor = requireActor(actor);
        CourseBO course = courseRepository.selectById(actor.tenantId(), courseId);
        if (course == null) {
            return new CourseProgressResponse(courseId, null, 0, 0, 0.0);
        }
        List<Long> chapterIds =
                courseChapterRepository.selectByCourseId(actor.tenantId(), courseId).stream()
                        .filter(chapter -> Integer.valueOf(1).equals(chapter.getStatus()))
                        .map(CourseChapterBO::getId)
                        .toList();
        if (chapterIds.isEmpty()) {
            return new CourseProgressResponse(courseId, course.getName(), 0, 0, 0.0);
        }
        Set<Long> sectionIds = new HashSet<>();
        for (CourseSectionBO section :
                courseSectionRepository.selectByChapterIds(actor.tenantId(), chapterIds)) {
            if (Integer.valueOf(1).equals(section.getStatus()) && section.getId() != null) {
                sectionIds.add(section.getId());
            }
        }
        int totalSections = sectionIds.size();
        if (totalSections == 0) {
            return new CourseProgressResponse(courseId, course.getName(), 0, 0, 0.0);
        }
        Map<Long, Set<Long>> knowledgeBySection = new HashMap<>();
        for (CourseKnowledgeBO link :
                courseKnowledgeRepository.selectByCourseId(actor.tenantId(), courseId)) {
            if (Integer.valueOf(1).equals(link.getStatus())
                    && link.getKnowledgeId() != null
                    && sectionIds.contains(link.getSectionId())) {
                knowledgeBySection
                        .computeIfAbsent(link.getSectionId(), id -> new HashSet<>())
                        .add(link.getKnowledgeId());
            }
        }
        Set<Long> masteredKnowledge = new HashSet<>();
        if (studentId != null) {
            abilityRepository.selectByStudent(actor.tenantId(), studentId).stream()
                    .filter(
                            ability ->
                                    ability.getKnowledgeId() != null
                                            && ability.getOverallMastery() != null
                                            && ability.getOverallMastery() >= MASTERED_THRESHOLD)
                    .forEach(ability -> masteredKnowledge.add(ability.getKnowledgeId()));
        }
        int completedSections = 0;
        for (Long sectionId : sectionIds) {
            Set<Long> knowledgeIds = knowledgeBySection.get(sectionId);
            if (knowledgeIds != null
                    && !knowledgeIds.isEmpty()
                    && masteredKnowledge.containsAll(knowledgeIds)) {
                completedSections++;
            }
        }
        double progress = Math.round(completedSections * 1000.0 / totalSections) / 10.0;
        return new CourseProgressResponse(
                courseId, course.getName(), completedSections, totalSections, progress);
    }

    /**
     * 开始学习某课程并落开课标记，事务内完成。
     * <p>学习记录表无课程列，开课以一条知识点为空的 LEARN 记录表示，submissionKey 写
     * {@code course-start:<courseId>} 标识课程；同一学生同一课程已有该标记时不重复建，
     * 重复调用幂等。写入前锁定学生行串行化同一学生的并发开课，唯一索引
     * （租户+学生+submissionKey）兜底防重。课程不存在、学生不存在或状态不为 1 时
     * 抛 {@code ServiceException} 且不落记录。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定读写范围
     * @param courseId 课程主键
     * @param studentId 学生主键
     * @return 课程详情
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public CourseResponse startLearning(ActorContext actor, Long courseId, Long studentId) {
        actor = requireActor(actor);
        CourseBO course =
                courseId == null ? null : courseRepository.selectById(actor.tenantId(), courseId);
        if (course == null) {
            throw new ServiceException("课程不存在");
        }
        if (studentId == null
                || !studentRepository.lockForStudentWrite(actor.tenantId(), studentId)) {
            throw new ServiceException("学生不存在或不可用");
        }
        StudentBO student = studentRepository.selectById(actor.tenantId(), studentId);
        if (student == null || !Integer.valueOf(1).equals(student.getStatus())) {
            throw new ServiceException("学生不存在或不可用");
        }
        String startKey = COURSE_START_KEY_PREFIX + courseId;
        boolean alreadyStarted =
                studyRecordRepository.selectByStudent(actor.tenantId(), studentId).stream()
                        .anyMatch(
                                record ->
                                        record.getRecordType() == RecordType.LEARN
                                                && startKey.equals(record.getSubmissionKey()));
        if (!alreadyStarted) {
            StudyRecordBO record = new StudyRecordBO();
            record.setStudentId(studentId);
            record.setRecordType(RecordType.LEARN);
            record.setSubmissionKey(startKey);
            record.setAnalysisApplied(false);
            record.setStatus(1);
            studyRecordRepository.insert(actor.tenantId(), record);
        }
        return MapstructUtils.convert(course, CourseResponse.class);
    }

    /**
     * 新建课程并落库，事务内完成；状态为空时按 1 写入。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识作为课程归属租户
     * @param request 课程名、学科编码、年级、简介、封面地址、教材主键、教师主键、总课时与状态
     * @return 落库后的课程响应
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public CourseResponse create(ActorContext actor, CourseRequest request) {
        actor = requireActor(actor);
        CourseBO bo = new CourseBO();
        bo.setName(request.getName());
        bo.setSubjectCode(request.getSubjectCode());
        bo.setGrade(request.getGrade());
        bo.setDescription(request.getDescription());
        bo.setCoverUrl(request.getCoverUrl());
        bo.setTextbookId(request.getTextbookId());
        bo.setTeacherId(request.getTeacherId());
        bo.setTotalHours(request.getTotalHours());
        bo.setStatus(request.getStatus() == null ? 1 : request.getStatus());
        courseRepository.insert(actor.tenantId(), bo);
        return MapstructUtils.convert(bo, CourseResponse.class);
    }

    /**
     * 覆盖更新课程档案，事务内完成。
     * <p>以入参主键定位，课程不存在时抛 {@code ServiceException}（课程不存在）；状态为空时保留原值，其余字段为空会覆盖清空原值。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定读写范围
     * @param request 课程主键及更新后的名称、学科编码、年级、简介、封面地址、教材主键、教师主键、总课时与状态
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void update(ActorContext actor, CourseRequest request) {
        actor = requireActor(actor);
        CourseBO bo = courseRepository.selectById(actor.tenantId(), request.getId());
        if (bo == null) {
            throw new ServiceException("课程不存在: " + request.getId());
        }
        bo.setName(request.getName());
        bo.setSubjectCode(request.getSubjectCode());
        bo.setGrade(request.getGrade());
        bo.setDescription(request.getDescription());
        bo.setCoverUrl(request.getCoverUrl());
        bo.setTextbookId(request.getTextbookId());
        bo.setTeacherId(request.getTeacherId());
        bo.setTotalHours(request.getTotalHours());
        if (request.getStatus() != null) bo.setStatus(request.getStatus());
        courseRepository.update(actor.tenantId(), bo);
    }

    /**
     * 按主键删除课程并级联清理其自有组成，事务内完成。
     * <p>课程不存在时抛 {@code ServiceException}（课程不存在）；已有学生开课记录
     * （学习记录 submissionKey 为 {@code course-start:<courseId>}）时拒绝删除，
     * 避免破坏学习历史，应改用下线状态。无历史引用时依次清理知识点关联、小节、章节，
     * 最后删除课程本身。
     *
     * @param actor 操作主体上下文，不得为空，取其租户标识限定删除范围
     * @param id 待删除课程主键
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteById(ActorContext actor, Long id) {
        actor = requireActor(actor);
        if (courseRepository.selectById(actor.tenantId(), id) == null) {
            throw new ServiceException("课程不存在: " + id);
        }
        if (studyRecordRepository.existsBySubmissionKey(
                actor.tenantId(), COURSE_START_KEY_PREFIX + id)) {
            throw new ServiceException("课程已有学生学习记录，不能删除");
        }
        List<Long> chapterIds =
                courseChapterRepository.selectByCourseId(actor.tenantId(), id).stream()
                        .map(CourseChapterBO::getId)
                        .toList();
        courseKnowledgeRepository.deleteByCourseId(actor.tenantId(), id);
        courseSectionRepository.deleteByChapterIds(actor.tenantId(), chapterIds);
        courseChapterRepository.deleteByCourseId(actor.tenantId(), id);
        courseRepository.deleteById(actor.tenantId(), id);
    }

    private static ActorContext requireActor(ActorContext actor) {
        return java.util.Objects.requireNonNull(actor, "actor is required");
    }
}
