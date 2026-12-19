package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.education.implementation.domain.QuestionPurpose;
import com.shiyu.ai.education.implementation.domain.QuestionType;
import com.shiyu.ai.education.implementation.domain.model.ExamBO;
import com.shiyu.ai.education.implementation.domain.model.ExamQuestionBO;
import com.shiyu.ai.education.implementation.domain.model.ExamSectionBO;
import com.shiyu.ai.education.implementation.domain.model.QuestionBO;
import com.shiyu.ai.education.implementation.domain.model.StudentBO;
import com.shiyu.ai.education.implementation.domain.port.repository.ExamRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.ExamTakingRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.QuestionRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.StudentRepository;
import com.shiyu.ai.education.implementation.web.dto.ExamPaperResponse;
import com.shiyu.ai.education.implementation.web.dto.ExamResponse;
import com.shiyu.ai.education.implementation.web.dto.ExamSummaryResponse;
import com.shiyu.ai.kernel.context.ActorContext;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 为已认证学生查询可参加考试、历史记录和不含答案的试卷。 */
@Service
public class ExamPaperQueryService {
    private final ExamRepository exams;
    private final ExamTakingRepository taking;
    private final QuestionRepository questions;
    private final Clock clock;
    private final ExamTakingSupport support;

    @Autowired
    public ExamPaperQueryService(
            ExamRepository exams,
            ExamTakingRepository taking,
            QuestionRepository questions,
            StudentRepository students) {
        this(exams, taking, questions, students, Clock.systemDefaultZone());
    }

    ExamPaperQueryService(
            ExamRepository exams,
            ExamTakingRepository taking,
            QuestionRepository questions,
            StudentRepository students,
            Clock clock) {
        this.exams = exams;
        this.taking = taking;
        this.questions = questions;
        this.clock = clock;
        this.support = new ExamTakingSupport(exams, taking, students, clock);
    }

    /** 按大题和题目顺序组装当前学生可参加考试的试卷。 */
    public ExamPaperResponse paper(ActorContext actor, Long examId) {
        StudentBO student = support.requireStudent(actor);
        ExamBO exam = support.requireAvailableExam(actor, examId, student);
        List<ExamSectionBO> sections = new ArrayList<>(taking.sections(actor.tenantId(), examId));
        List<ExamQuestionBO> links = new ArrayList<>(taking.questions(actor.tenantId(), examId));
        if (sections.isEmpty() || links.isEmpty()) throw new ServiceException("考试尚未配置题目");
        sections.sort(Comparator.comparing(ExamSectionBO::getOrderNo));
        links.sort(Comparator.comparing(ExamQuestionBO::getOrderNo));

        List<Long> questionIds = links.stream()
                .map(ExamQuestionBO::getQuestionId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, QuestionBO> questionsById = new HashMap<>();
        for (QuestionBO question : questions.selectByIds(actor.tenantId(), questionIds)) {
            if (question != null && question.getId() != null) {
                questionsById.putIfAbsent(question.getId(), question);
            }
        }

        List<ExamPaperResponse.Section> visibleSections = new ArrayList<>();
        for (ExamSectionBO section : sections) {
            List<ExamPaperResponse.Question> visibleQuestions = new ArrayList<>();
            for (ExamQuestionBO link : links) {
                if (!Objects.equals(link.getSectionId(), section.getId())) continue;
                QuestionBO question = questionsById.get(link.getQuestionId());
                if (question == null || !Objects.equals(question.getStatus(), 1)
                        || question.getType() != QuestionType.CHOICE
                        || question.getPurpose() != QuestionPurpose.EXAM_PRIVATE
                        || link.getScore() == null || link.getScore().signum() <= 0) {
                    throw new ServiceException("试卷包含不可用题目");
                }
                visibleQuestions.add(
                        new ExamPaperResponse.Question(
                                link.getId(),
                                question.getId(),
                                question.getTitle(),
                                question.getType().getCode(),
                                link.getScore(),
                                ExamTakingSupport.options(question.getOptions())));
            }
            if (!visibleQuestions.isEmpty()) {
                visibleSections.add(
                        new ExamPaperResponse.Section(
                                section.getId(), section.getName(), section.getOrderNo(), visibleQuestions));
            }
        }
        if (visibleSections.isEmpty()
                || visibleSections.stream().mapToInt(section -> section.questions().size()).sum()
                        != links.size()) {
            throw new ServiceException("试卷题目关联不完整");
        }
        return new ExamPaperResponse(
                exam.getId(),
                null,
                exam.getName(),
                exam.getSubjectCode(),
                exam.getGrade(),
                exam.getDurationMin(),
                exam.getTotalScore(),
                null,
                List.copyOf(visibleSections));
    }

    /** 分页列出当前学生所在年级、当前时间窗口内可参加的考试。 */
    public PageData<ExamResponse> available(ActorContext actor, String subjectCode,
            int pageNum, int pageSize) {
        StudentBO student = support.requireStudent(actor);
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new ServiceException("分页参数无效");
        }
        PageData<ExamBO> page = exams.selectAvailable(actor.tenantId(), student.getGrade(),
                subjectCode, LocalDateTime.now(clock), pageNum, pageSize);
        return new PageData<>(MapstructUtils.convert(page.getItems(), ExamResponse.class),
                page.getTotal());
    }

    /** 列出开放中的考试，仅附带已认证学生本人的作答状态。 */
    public PageData<ExamSummaryResponse> availableSummaries(ActorContext actor,
            String subjectCode, int pageNum, int pageSize) {
        StudentBO student = support.requireStudent(actor);
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new ServiceException("分页参数无效");
        }
        var page = exams.selectAvailable(actor.tenantId(), student.getGrade(),
                subjectCode, LocalDateTime.now(clock), pageNum, pageSize);
        return new PageData<>(page.getItems().stream()
                .map(exam -> summarize(exam, taking.findAttemptByExamStudent(
                        actor.tenantId(), exam.getId(), student.getId())))
                .toList(), page.getTotal());
    }

    /** 即使考试时间窗口已关闭，仍返回学生此前的作答记录。 */
    @Transactional(rollbackFor = Exception.class)
    public PageData<ExamSummaryResponse> history(ActorContext actor, int pageNum, int pageSize) {
        StudentBO student = support.requireStudent(actor);
        if (pageNum < 1 || pageSize < 1 || pageSize > 100) {
            throw new ServiceException("分页参数无效");
        }
        support.settleExpiredAttempts(actor.tenantId(), student.getId());
        PageData<ExamTakingRepository.Attempt> attemptsPage = taking.findHistoryPageByStudent(
                actor.tenantId(), student.getId(), pageNum, pageSize);
        List<Long> examIds = attemptsPage.getItems().stream()
                .map(ExamTakingRepository.Attempt::examId).distinct().toList();
        Map<Long, ExamBO> examsById = new HashMap<>();
        for (ExamBO exam : exams.selectByIds(actor.tenantId(), examIds)) {
            examsById.put(exam.getId(), exam);
        }
        List<ExamSummaryResponse> entries = new ArrayList<>();
        for (ExamTakingRepository.Attempt attempt : attemptsPage.getItems()) {
            ExamBO exam = examsById.get(attempt.examId());
            if (exam != null) entries.add(summarize(exam, attempt));
        }
        return new PageData<>(entries, attemptsPage.getTotal());
    }

    private ExamSummaryResponse summarize(ExamBO exam, ExamTakingRepository.Attempt attempt) {
        String state = "NOT_STARTED";
        if (attempt != null) {
            state = "STARTED".equals(attempt.status())
                    && attempt.deadlineAt() != null
                    && !LocalDateTime.now(clock).isBefore(attempt.deadlineAt())
                            ? "EXPIRED" : attempt.status();
            if ("STARTED".equals(state)) state = "IN_PROGRESS";
        }
        return new ExamSummaryResponse(exam.getId(), exam.getName(), exam.getType(),
                exam.getSubjectCode(), exam.getGrade(), exam.getDurationMin(),
                exam.getTotalScore(), attempt == null ? null : attempt.id(), state,
                attempt == null ? null : support.toInstant(attempt.deadlineAt()),
                attempt == null ? null : attempt.score());
    }
}
