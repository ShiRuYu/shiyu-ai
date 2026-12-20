package com.shiyu.ai.education.implementation.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

/**
 * 艾宾浩斯遗忘曲线计算：固定 6 轮复习间隔（学习后 1/3/7/15/30/90 天）
 * 与逐轮衰减系数，用于估算掌握度、推算复习日期。无状态纯计算，不落库。
 */
public final class EbbinghausCurve {

    /** 各轮复习距学习日的间隔天数，下标加 1 即轮次。 */
    public static final int[] INTERVALS_DAYS = {1, 3, 7, 15, 30, 90};

    /** 各轮遗忘衰减系数 λ，下标 0 对应尚未复习；轮次越高衰减越慢。 */
    private static final double[] LAMBDAS = {0.20, 0.15, 0.10, 0.07, 0.04, 0.02, 0.01};

    private EbbinghausCurve() {}

    /**
     * 按指数衰减 exp(-λ × 距上次学习天数) 估算当前掌握度，λ 由已完成轮次决定，
     * 轮次超过系数表长度时按最后一档（衰减最慢）计。lastStudyAt 晚于当前时间时结果可能大于 1。
     *
     * @param lastStudyAt 上次学习或复习的时刻。
     * @param reviewRound 已完成的复习轮次，0 表示尚未复习。
     * @return 掌握度估算值，正常在 0-1 之间，越接近 1 记得越牢。
     */
    public static double mastery(Instant lastStudyAt, int reviewRound) {
        double lambda = LAMBDAS[Math.min(reviewRound, LAMBDAS.length - 1)];
        long days = Duration.between(lastStudyAt, Instant.now()).toDays();
        return Math.exp(-lambda * days);
    }

    /**
     * 把学习日分别加上 1/3/7/15/30/90 天，得到全部 6 轮复习日期。
     *
     * @param learnedAt 首次学习日期。
     * @return 6 个复习日期，按日期升序排列。
     */
    public static List<LocalDate> scheduleReviewDates(LocalDate learnedAt) {
        return Arrays.stream(INTERVALS_DAYS).mapToObj(learnedAt::plusDays).toList();
    }

    /**
     * 按距上次学习的天数推算已到期的复习轮次：不超过 1 天为 0 轮，
     * 2-3 天为 1 轮，依此类推，超过 90 天封顶为 6 轮。
     *
     * @param lastStudyAt 上次学习或复习的时刻。
     * @return 已到期的复习轮次，取值 0-6。
     */
    public static int currentRound(Instant lastStudyAt) {
        long days = Duration.between(lastStudyAt, Instant.now()).toDays();
        int round = 0;
        for (int interval : INTERVALS_DAYS) {
            if (days <= interval) {
                break;
            }
            round++;
        }
        return Math.min(round, INTERVALS_DAYS.length);
    }
}
