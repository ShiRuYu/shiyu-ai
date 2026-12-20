package com.shiyu.ai.education.implementation.web.dto;

/**
 * 某学生的学习概览：总学习天数、涉及知识点数、已掌握知识点数（综合掌握度达到 60）、
 * 练习题量、平均正确率（百分制）、近 7 天学习时长（小时）与连续学习天数。
 */
public record OverviewResponse(
        Integer totalStudyDays,
        Integer totalKnowledge,
        Integer masteredKnowledge,
        Integer totalQuestions,
        Double accuracy,
        Double weeklyHours,
        Integer streakDays) {}
