package com.shiyu.ai.education.implementation.web.dto;

/**
 * 某学生某课程的学习进度：已完成小节数（小节知识点综合掌握度全部达到 60）、
 * 总小节数（状态为 1 的章节下状态为 1 的小节）与百分比进度（0-100，一位小数）。
 */
public record CourseProgressResponse(
        Long courseId,
        String courseName,
        Integer completedSections,
        Integer totalSections,
        Double progress) {}
