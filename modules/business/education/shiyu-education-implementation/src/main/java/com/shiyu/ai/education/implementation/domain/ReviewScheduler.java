package com.shiyu.ai.education.implementation.domain;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 把艾宾浩斯间隔换算成具体的复习安排（学生 + 知识点 + 日期 + 轮次）。
 * 只生成计划对象，不写库，落库为复习任务由调用方负责。
 */
@Slf4j
@Component
public class ReviewScheduler {

    /**
     * 一次待安排的复习。
     *
     * @param studentId 要复习的学生。
     * @param knowledgeId 要复习的知识点。
     * @param reviewDate 本轮复习的到期日期。
     * @param reviewRound 轮次，取值 1-6。
     */
    public record ReviewTask(
            Long studentId, Long knowledgeId, LocalDate reviewDate, int reviewRound) {}

    /**
     * 学生学完一个知识点后，一次性排满 6 轮复习：先按系统时区把 learnedAt 换算为学习日，
     * 再分别加 1/3/7/15/30/90 天，轮次依次为 1-6。
     *
     * @param studentId 刚学完该知识点的学生。
     * @param knowledgeId 刚学完的知识点。
     * @param learnedAt 学习完成的时刻。
     * @return 6 条复习安排，按轮次升序排列。
     */
    public List<ReviewTask> scheduleAfterLearning(
            Long studentId, Long knowledgeId, Instant learnedAt) {
        LocalDate learnedDate = LocalDate.ofInstant(learnedAt, java.time.ZoneId.systemDefault());
        List<LocalDate> dates = EbbinghausCurve.scheduleReviewDates(learnedDate);

        return dates.stream()
                .map(date -> new ReviewTask(studentId, knowledgeId, date, dates.indexOf(date) + 1))
                .toList();
    }

    /**
     * 推算下一次复习：先按距上次学习天数算出当前轮次，再以上次学习日期为基准
     * 加该轮间隔得到到期日，逾期未复习时到期日可能是过去日期。6 轮已走完时返回 null，表示不再安排。
     *
     * @param studentId 要复习的学生。
     * @param knowledgeId 要复习的知识点。
     * @param lastStudyAt 上次学习或复习的时刻。
     * @return 下一次复习安排；已超过 90 天间隔、复习周期结束时返回 null。
     */
    public ReviewTask nextReview(Long studentId, Long knowledgeId, Instant lastStudyAt) {
        int round = EbbinghausCurve.currentRound(lastStudyAt);
        if (round >= EbbinghausCurve.INTERVALS_DAYS.length) {
            return null;
        }
        LocalDate nextDate =
                LocalDate.ofInstant(lastStudyAt, java.time.ZoneId.systemDefault())
                        .plusDays(EbbinghausCurve.INTERVALS_DAYS[round]);
        return new ReviewTask(studentId, knowledgeId, nextDate, round + 1);
    }
}
