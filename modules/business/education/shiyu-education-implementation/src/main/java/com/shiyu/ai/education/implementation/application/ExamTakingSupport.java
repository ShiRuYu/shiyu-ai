package com.shiyu.ai.education.implementation.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.education.implementation.domain.model.ExamBO;
import com.shiyu.ai.education.implementation.domain.model.StudentBO;
import com.shiyu.ai.education.implementation.domain.port.repository.ExamRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.ExamTakingRepository;
import com.shiyu.ai.education.implementation.domain.port.repository.StudentRepository;
import com.shiyu.ai.education.implementation.web.dto.ExamPaperResponse;
import com.shiyu.ai.education.implementation.web.dto.ExamResultResponse;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 考试查询与作答服务共享的学生校验、考试可用性校验和到期结算逻辑。 */
final class ExamTakingSupport {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};

    private final ExamRepository exams;
    private final ExamTakingRepository taking;
    private final StudentRepository students;
    private final Clock clock;

    ExamTakingSupport(
            ExamRepository exams,
            ExamTakingRepository taking,
            StudentRepository students,
            Clock clock) {
        this.exams = exams;
        this.taking = taking;
        this.students = students;
        this.clock = clock;
    }

    /** 返回当前登录账号关联的可用学生档案，不可用时拒绝继续考试流程。 */
    StudentBO requireStudent(ActorContext actor) {
        if (actor == null || actor.userId() == null || actor.tenantId() == null) {
            throw new ServiceException("无法识别当前学生");
        }
        StudentBO student = students.selectByUserId(actor.tenantId(), actor.userId().value());
        if (student == null || student.getId() == null || !Objects.equals(student.getStatus(), 1)) {
            throw new ServiceException("当前账号未关联可用的学生档案");
        }
        return student;
    }

    /** 返回当前学生所在年级、当前时间窗口内可参加的考试。 */
    ExamBO requireAvailableExam(ActorContext actor, Long examId, StudentBO student) {
        ExamBO exam = exams.selectById(actor.tenantId(), examId);
        LocalDateTime now = LocalDateTime.now(clock);
        if (exam == null
                || !Objects.equals(exam.getStatus(), 1)
                || exam.getStartTime() == null
                || exam.getEndTime() == null
                || now.isBefore(exam.getStartTime())
                || !now.isBefore(exam.getEndTime())
                || !Objects.equals(student.getGrade(), exam.getGrade())) {
            throw new ServiceException("考试当前不可参加");
        }
        return exam;
    }

    /** 将考试本地时间转换为对外返回的绝对时间，空时间保持为空。 */
    Instant toInstant(LocalDateTime time) {
        return time == null ? null : time.atZone(clock.getZone()).toInstant();
    }

    /** 分批结算指定学生全部已到期的进行中作答记录。 */
    void settleExpiredAttempts(TenantId tenantId, Long studentId) {
        LocalDateTime now = LocalDateTime.now(clock);
        Long afterAttemptId = null;
        while (true) {
            List<ExamTakingRepository.Attempt> expired = taking.findExpiredAttemptsByStudent(
                    tenantId, studentId, now, afterAttemptId, 100);
            if (expired.isEmpty()) return;
            for (ExamTakingRepository.Attempt attempt : expired) {
                finalizeExpired(tenantId, attempt, now);
                afterAttemptId = attempt.id();
            }
        }
    }

    /** 按快照中的已保存答案结算一条到期作答记录。 */
    ExamResultResponse finalizeExpired(
            TenantId tenantId, ExamTakingRepository.Attempt attempt, LocalDateTime now) {
        if (taking.claimAttempt(tenantId, attempt.id(), "FINALIZING", now, false) != 1) {
            return resolvedAfterRace(tenantId, attempt.id());
        }
        List<ExamTakingRepository.AttemptQuestion> snapshots =
                taking.attemptQuestions(tenantId, attempt.id());
        if (snapshots.isEmpty()) throw new ServiceException("考试题目快照不存在");
        BigDecimal total = BigDecimal.ZERO;
        List<ExamResultResponse.QuestionResult> results = new ArrayList<>();
        for (var snapshot : snapshots) {
            String answer = normalized(snapshot.answer());
            BigDecimal score = !answer.isBlank()
                    && answer.equalsIgnoreCase(normalized(snapshot.correctAnswer()))
                            ? snapshot.maxScore() : BigDecimal.ZERO;
            taking.saveAnswer(tenantId, snapshot.id(), answer, score);
            total = total.add(score);
            results.add(resultQuestion(snapshot, answer, score));
        }
        if (taking.finishAttempt(tenantId, attempt.id(), total, now,
                "EXPIRED") != 1) {
            throw new ServiceException("考试结算状态已改变，请刷新结果");
        }
        return new ExamResultResponse(attempt.id(), attempt.examId(), "EXPIRED", total,
                attempt.totalScore(), toInstant(now), List.copyOf(results));
    }

    /** 并发结算或提交后读取已落库的终态结果，未终态时要求调用方刷新。 */
    ExamResultResponse resolvedAfterRace(TenantId tenantId, Long attemptId) {
        var latest = taking.findAttemptById(tenantId, attemptId);
        if (latest == null) throw new ServiceException("考试记录不存在");
        if ("SUBMITTED".equals(latest.status()) || "EXPIRED".equals(latest.status())) {
            return completedResult(latest, taking.attemptQuestions(tenantId, attemptId));
        }
        throw new ServiceException("考试状态已改变，请刷新后重试");
    }

    /** 用已保存的逐题答案和得分组装已完成考试的结果。 */
    ExamResultResponse completedResult(
            ExamTakingRepository.Attempt attempt,
            List<ExamTakingRepository.AttemptQuestion> snapshots) {
        return new ExamResultResponse(
                attempt.id(), attempt.examId(), attempt.status(), attempt.score(),
                attempt.totalScore(), toInstant(attempt.submittedAt()),
                snapshots.stream()
                        .map(snapshot -> resultQuestion(
                                snapshot, snapshot.answer(), snapshot.awardedScore()))
                        .toList());
    }

    /** 将一道题的快照、作答和得分转换为结果明细。 */
    static ExamResultResponse.QuestionResult resultQuestion(
            ExamTakingRepository.AttemptQuestion snapshot, String answer, BigDecimal score) {
        return new ExamResultResponse.QuestionResult(
                snapshot.questionId(), snapshot.title(), answer, snapshot.correctAnswer(),
                snapshot.analysis(), score, snapshot.maxScore());
    }

    /** 去除答案首尾空白，空答案统一表示为长度为零的字符串。 */
    static String normalized(String value) {
        return value == null ? "" : value.trim();
    }

    /** 解析题目选项标签并按顺序生成 A、B、C 等选项值。 */
    static List<ExamPaperResponse.Option> options(String encoded) {
        if (encoded == null || encoded.isBlank()) return List.of();
        try {
            List<String> labels = JSON.readValue(encoded, STRING_LIST);
            if (labels == null || labels.size() < 2 || labels.size() > 26) {
                throw new ServiceException("题目选项数量无效");
            }
            List<ExamPaperResponse.Option> result = new ArrayList<>();
            for (int index = 0; index < labels.size(); index++) {
                String label = labels.get(index);
                if (label == null || label.isBlank()) {
                    throw new ServiceException("题目选项内容无效");
                }
                String value = String.valueOf((char) ('A' + index));
                result.add(new ExamPaperResponse.Option(value, label));
            }
            return List.copyOf(result);
        } catch (Exception error) {
            throw new ServiceException("题目选项格式无效");
        }
    }
}
