package com.shiyu.ai.education.implementation.application;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.education.implementation.domain.QuestionType;
import com.shiyu.ai.education.implementation.domain.model.ExamBO;
import com.shiyu.ai.education.implementation.domain.model.QuestionBO;
import com.shiyu.ai.education.implementation.domain.model.StudentBO;
import com.shiyu.ai.education.implementation.domain.port.repository.ExamRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.ExamTakingRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.QuestionRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.StudentRepository;
import com.shiyu.ai.education.implementation.web.dto.ExamPaperResponse;
import com.shiyu.ai.education.implementation.web.dto.ExamResultResponse;
import com.shiyu.ai.education.implementation.web.request.SubmitExamRequest;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 管理已认证学生的考试作答生命周期，包括开考、草稿、交卷判分和到期结算。 */
@Service
public class ExamTakingService {
    private final ExamRepository exams;
    private final ExamTakingRepository taking;
    private final QuestionRepository questions;
    private final StudentRepository students;
    private final ExamPaperQueryService paperQuery;
    private final Clock clock;
    private final ExamTakingSupport support;

    @Autowired
    public ExamTakingService(
            ExamRepository exams,
            ExamTakingRepository taking,
            QuestionRepository questions,
            StudentRepository students,
            ExamPaperQueryService paperQuery) {
        this(exams, taking, questions, students, paperQuery, Clock.systemDefaultZone());
    }

    ExamTakingService(
            ExamRepository exams,
            ExamTakingRepository taking,
            QuestionRepository questions,
            StudentRepository students,
            ExamPaperQueryService paperQuery,
            Clock clock) {
        this.exams = exams;
        this.taking = taking;
        this.questions = questions;
        this.students = students;
        this.paperQuery = paperQuery;
        this.clock = clock;
        this.support = new ExamTakingSupport(exams, taking, students, clock);
    }

    /** 结算由可信后台任务选出的一条到期作答记录。 */
    @Transactional(rollbackFor = Exception.class)
    public void settleExpiredAttempt(TenantId tenantId, Long attemptId) {
        TenantScope.requireMatches(tenantId);
        var attempt = taking.findAttemptById(tenantId, attemptId);
        LocalDateTime now = LocalDateTime.now(clock);
        if (attempt == null || !"STARTED".equals(attempt.status())
                || attempt.deadlineAt() == null || now.isBefore(attempt.deadlineAt())) {
            return;
        }
        support.finalizeExpired(tenantId, attempt, now);
    }

    /** 首次开始考试，或重新打开学生已有的进行中试卷快照。 */
    @Transactional(rollbackFor = Exception.class)
    public ExamPaperResponse start(ActorContext actor, Long examId) {
        StudentBO student = support.requireStudent(actor);
        if (!students.lockForStudentWrite(actor.tenantId(), student.getId())) {
            throw new ServiceException("当前学生档案不可用");
        }
        ExamBO exam = exams.selectById(actor.tenantId(), examId);
        var existing = taking.findAttemptByExamStudent(actor.tenantId(), examId, student.getId());
        LocalDateTime now = LocalDateTime.now(clock);
        if (existing != null) {
            if (exam == null || !Objects.equals(exam.getGrade(), student.getGrade())) {
                throw new ServiceException("考试记录不存在");
            }
            if ("STARTED".equals(existing.status())
                    && existing.deadlineAt() != null
                    && !now.isBefore(existing.deadlineAt())) {
                support.finalizeExpired(actor.tenantId(), existing, now);
                return closedPaper(exam, existing, actor);
            }
            if ("SUBMITTED".equals(existing.status()) || "EXPIRED".equals(existing.status())) {
                return closedPaper(exam, existing, actor);
            }
            if (!"STARTED".equals(existing.status()) || existing.deadlineAt() == null) {
                throw new ServiceException("本次考试状态无效");
            }
            return paperFromSnapshot(exam, existing,
                    taking.attemptQuestions(actor.tenantId(), existing.id()));
        }

        exam = support.requireAvailableExam(actor, examId, student);

        ExamPaperResponse visible = paperQuery.paper(actor, examId);
        List<Long> questionIds = visible.sections().stream()
                .flatMap(section -> section.questions().stream())
                .map(ExamPaperResponse.Question::questionId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, QuestionBO> sourcesById = new HashMap<>();
        for (QuestionBO source : questions.selectByIds(actor.tenantId(), questionIds)) {
            if (source != null && source.getId() != null) {
                sourcesById.putIfAbsent(source.getId(), source);
            }
        }
        LocalDateTime deadline = now.plusMinutes(exam.getDurationMin());
        if (deadline.isAfter(exam.getEndTime())) deadline = exam.getEndTime();
        var attempt = taking.insertAttempt(
                actor.tenantId(),
                new ExamTakingRepository.Attempt(
                        null, examId, student.getId(), "STARTED", now, deadline, null,
                        null, BigDecimal.valueOf(exam.getTotalScore())));
        for (ExamPaperResponse.Section section : visible.sections()) {
            int order = 0;
            for (ExamPaperResponse.Question visibleQuestion : section.questions()) {
                QuestionBO source = sourcesById.get(visibleQuestion.questionId());
                if (source == null || source.getAnswer() == null
                        || source.getType() != QuestionType.CHOICE
                        || ExamTakingSupport.options(source.getOptions()).stream().noneMatch(option ->
                                option.value().equalsIgnoreCase(source.getAnswer()))) {
                    throw new ServiceException("试卷包含缺少答案的题目");
                }
                taking.insertAttemptQuestion(
                        actor.tenantId(),
                        new ExamTakingRepository.AttemptQuestion(
                                null, attempt.id(), visibleQuestion.id(), source.getId(),
                                section.id(), section.name(), section.orderNo(), ++order,
                                source.getTitle(), source.getType(),
                                source.getOptions(), source.getAnswer(), source.getAnalysis(),
                                visibleQuestion.score(), null, null));
            }
        }
        return new ExamPaperResponse(
                visible.examId(), attempt.id(), visible.name(), visible.subjectCode(),
                visible.grade(), visible.durationMin(), visible.totalScore(),
                support.toInstant(deadline), visible.sections());
    }

    /** 在同一事务中保存所有答案并完成本次作答。 */
    @Transactional(rollbackFor = Exception.class)
    public ExamResultResponse submit(
            ActorContext actor, Long attemptId, SubmitExamRequest request) {
        var attempt = requireOwnedAttempt(actor, attemptId);
        if ("SUBMITTED".equals(attempt.status()) || "EXPIRED".equals(attempt.status())) {
            return support.completedResult(attempt,
                    taking.attemptQuestions(actor.tenantId(), attemptId));
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (!"STARTED".equals(attempt.status()) || attempt.deadlineAt() == null) {
            throw new ServiceException("考试状态不可提交");
        }
        if (!now.isBefore(attempt.deadlineAt())) {
            return support.finalizeExpired(actor.tenantId(), attempt, now);
        }
        if (request == null || request.answers() == null) {
            throw new ServiceException("答题内容不能为空");
        }
        if (taking.claimAttempt(actor.tenantId(), attemptId, "FINALIZING", now, true) != 1) {
            return support.resolvedAfterRace(actor.tenantId(), attemptId);
        }
        List<ExamTakingRepository.AttemptQuestion> snapshots =
                taking.attemptQuestions(actor.tenantId(), attemptId);
        if (snapshots.isEmpty()) throw new ServiceException("考试题目快照不存在");
        Map<Long, String> answers = new HashMap<>();
        Set<Long> known = new HashSet<>();
        for (var snapshot : snapshots) known.add(snapshot.questionId());
        for (SubmitExamRequest.Answer answer : request.answers()) {
            if (answer == null || answer.questionId() == null
                    || !known.contains(answer.questionId())
                    || answers.containsKey(answer.questionId())) {
                throw new ServiceException("答题包含未知或重复的题目");
            }
            String value = answer.answer() == null ? "" : answer.answer().trim();
            if (value.length() > 10_000) throw new ServiceException("答案内容过长");
            answers.put(answer.questionId(), value);
        }
        BigDecimal total = BigDecimal.ZERO;
        List<ExamResultResponse.QuestionResult> results = new ArrayList<>();
        for (var snapshot : snapshots) {
            String submitted = ExamTakingSupport.normalized(answers.get(snapshot.questionId()));
            String answer = submitted.isBlank()
                    ? ExamTakingSupport.normalized(snapshot.answer()) : submitted;
            validateAnswer(snapshot, answer);
            BigDecimal score = ExamTakingSupport.normalized(answer)
                    .equalsIgnoreCase(ExamTakingSupport.normalized(snapshot.correctAnswer()))
                    && !answer.isBlank() ? snapshot.maxScore() : BigDecimal.ZERO;
            taking.saveAnswer(actor.tenantId(), snapshot.id(), answer, score);
            total = total.add(score);
            results.add(ExamTakingSupport.resultQuestion(snapshot, answer, score));
        }
        LocalDateTime submittedAt = LocalDateTime.now(clock);
        if (taking.finishAttempt(actor.tenantId(), attemptId, total, submittedAt,
                "SUBMITTED") != 1) {
            throw new ServiceException("考试提交状态已改变，请刷新结果");
        }
        return new ExamResultResponse(attemptId, attempt.examId(), "SUBMITTED", total,
                attempt.totalScore(), support.toInstant(submittedAt), List.copyOf(results));
    }

    /** 返回学生本人已完成考试的结果，到期未交卷时先完成结算。 */
    @Transactional(rollbackFor = Exception.class)
    public ExamResultResponse result(ActorContext actor, Long attemptId) {
        var attempt = requireOwnedAttempt(actor, attemptId);
        if ("STARTED".equals(attempt.status()) && attempt.deadlineAt() != null
                && !LocalDateTime.now(clock).isBefore(attempt.deadlineAt())) {
            return support.finalizeExpired(actor.tenantId(), attempt, LocalDateTime.now(clock));
        }
        if (!"SUBMITTED".equals(attempt.status()) && !"EXPIRED".equals(attempt.status())) {
            throw new ServiceException("考试尚未提交");
        }
        return support.completedResult(attempt, taking.attemptQuestions(actor.tenantId(), attemptId));
    }

    /** 保存学生的一条答案，不暴露正确答案，也不改变分数。 */
    @Transactional(rollbackFor = Exception.class)
    public void saveDraft(ActorContext actor, Long attemptId, SubmitExamRequest.Answer answer) {
        var attempt = requireOwnedAttempt(actor, attemptId);
        LocalDateTime now = LocalDateTime.now(clock);
        if (!"STARTED".equals(attempt.status()) || attempt.deadlineAt() == null
                || !now.isBefore(attempt.deadlineAt())
                || taking.claimAttempt(actor.tenantId(), attemptId, "STARTED", now, true) != 1) {
            throw new ServiceException("考试已过答题期限");
        }
        if (answer == null || answer.questionId() == null) {
            throw new ServiceException("答题题目无效");
        }
        var snapshot = taking.attemptQuestions(actor.tenantId(), attemptId).stream()
                .filter(item -> answer.questionId().equals(item.questionId()))
                .findFirst().orElseThrow(() -> new ServiceException("答题题目无效"));
        String value = ExamTakingSupport.normalized(answer.answer());
        validateAnswer(snapshot, value);
        taking.saveDraftAnswer(actor.tenantId(), snapshot.id(), value);
    }

    /** 仅返回学生已保存的选项，不返回试卷快照中的答案。 */
    public Map<Long, String> draft(ActorContext actor, Long attemptId) {
        var attempt = requireOwnedAttempt(actor, attemptId);
        if (!"STARTED".equals(attempt.status()) || attempt.deadlineAt() == null
                || !LocalDateTime.now(clock).isBefore(attempt.deadlineAt())) {
            throw new ServiceException("考试已结束");
        }
        Map<Long, String> saved = new HashMap<>();
        for (var question : taking.attemptQuestions(actor.tenantId(), attemptId)) {
            if (question.answer() != null) saved.put(question.questionId(), question.answer());
        }
        return Map.copyOf(saved);
    }

    private ExamTakingRepository.Attempt requireOwnedAttempt(ActorContext actor, Long attemptId) {
        StudentBO student = support.requireStudent(actor);
        var attempt = taking.findAttemptById(actor.tenantId(), attemptId);
        if (attempt == null || !Objects.equals(attempt.studentId(), student.getId())) {
            throw new ServiceException("考试记录不存在");
        }
        return attempt;
    }

    private ExamPaperResponse paperFromSnapshot(
            ExamBO exam,
            ExamTakingRepository.Attempt attempt,
            List<ExamTakingRepository.AttemptQuestion> snapshots) {
        if (snapshots.isEmpty()) throw new ServiceException("考试题目快照不存在");
        List<ExamTakingRepository.AttemptQuestion> ordered = new ArrayList<>(snapshots);
        ordered.sort(Comparator
                .comparing(ExamTakingRepository.AttemptQuestion::sectionOrderNo)
                .thenComparing(ExamTakingRepository.AttemptQuestion::orderNo));
        Map<Long, List<ExamPaperResponse.Question>> grouped = new LinkedHashMap<>();
        Map<Long, ExamTakingRepository.AttemptQuestion> sectionHeads = new LinkedHashMap<>();
        for (var snapshot : ordered) {
            sectionHeads.putIfAbsent(snapshot.sectionId(), snapshot);
            grouped.computeIfAbsent(snapshot.sectionId(), ignored -> new ArrayList<>())
                    .add(new ExamPaperResponse.Question(
                            snapshot.examQuestionId(), snapshot.questionId(), snapshot.title(),
                            snapshot.type().getCode(), snapshot.maxScore(),
                            ExamTakingSupport.options(snapshot.optionsJson())));
        }
        List<ExamPaperResponse.Section> visible = new ArrayList<>();
        for (var entry : grouped.entrySet()) {
            var head = sectionHeads.get(entry.getKey());
            visible.add(new ExamPaperResponse.Section(
                    entry.getKey(), head.sectionName(), head.sectionOrderNo(),
                    List.copyOf(entry.getValue())));
        }
        return new ExamPaperResponse(
                exam.getId(), attempt.id(), exam.getName(), exam.getSubjectCode(),
                exam.getGrade(), exam.getDurationMin(), exam.getTotalScore(),
                support.toInstant(attempt.deadlineAt()), List.copyOf(visible));
    }

    private ExamPaperResponse closedPaper(ExamBO exam,
            ExamTakingRepository.Attempt attempt, ActorContext actor) {
        var paper = paperFromSnapshot(exam, attempt,
                taking.attemptQuestions(actor.tenantId(), attempt.id()));
        return new ExamPaperResponse(paper.examId(), paper.attemptId(), paper.name(),
                paper.subjectCode(), paper.grade(), paper.durationMin(), paper.totalScore(),
                Instant.EPOCH, paper.sections());
    }

    private static void validateAnswer(ExamTakingRepository.AttemptQuestion snapshot,
            String answer) {
        if (answer.length() > 10_000) throw new ServiceException("答案内容过长");
        if (snapshot.type() == QuestionType.CHOICE && !answer.isBlank()
                && ExamTakingSupport.options(snapshot.optionsJson()).stream()
                        .noneMatch(option -> option.value().equalsIgnoreCase(answer))) {
            throw new ServiceException("选择题答案无效");
        }
    }
}
