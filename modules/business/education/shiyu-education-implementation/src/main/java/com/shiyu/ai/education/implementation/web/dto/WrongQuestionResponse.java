package com.shiyu.ai.education.implementation.web.dto;

import com.shiyu.ai.education.implementation.domain.model.WrongQuestionBO;

import io.github.linpeilie.annotations.AutoMapper;

/**
 * 错题响应：错题本列表返回前端，由 WrongQuestionBO 经 AutoMapper 映射，
 * 题干与正确答案由服务层回填。
 *
 * @param id 错题记录标识
 * @param studentId 学生标识
 * @param questionId 题目标识
 * @param knowledgeId 所属知识点标识
 * @param questionTitle 题干
 * @param studentAnswer 学生最近一次作答
 * @param correctAnswer 参考答案
 * @param correctTimes 连续答对次数，上限 2；满 2 视为已攻克，答错清零
 */
@AutoMapper(target = WrongQuestionBO.class)
public record WrongQuestionResponse(
        Long id,
        Long studentId,
        Long questionId,
        Long knowledgeId,
        String questionTitle,
        String studentAnswer,
        String correctAnswer,
        Integer correctTimes) {}
