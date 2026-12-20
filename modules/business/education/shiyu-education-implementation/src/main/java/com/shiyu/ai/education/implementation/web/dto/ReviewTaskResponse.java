package com.shiyu.ai.education.implementation.web.dto;

import com.shiyu.ai.education.implementation.domain.model.ReviewTaskBO;

import io.github.linpeilie.annotations.AutoMapper;

import java.time.LocalDateTime;

/**
 * 复习任务响应：复习计划列表返回前端，由 ReviewTaskBO 经 AutoMapper 映射。
 *
 * @param id 任务标识
 * @param studentId 学生标识
 * @param knowledgeId 待复习知识点标识
 * @param knowledgeName 知识点名称，组装时回填
 * @param reviewRound 复习轮次，从 1 起
 * @param reviewDate 计划复习日期，yyyy-MM-dd 字符串
 * @param status 状态编码
 * @param statusDesc 状态中文描述，前端直接展示
 * @param resultScore 完成得分，未完成为 null
 * @param completedAt 完成时间，未完成为 null
 */
@AutoMapper(target = ReviewTaskBO.class)
public record ReviewTaskResponse(
        Long id,
        Long studentId,
        Long knowledgeId,
        String knowledgeName,
        Integer reviewRound,
        String reviewDate,
        Integer status,
        String statusDesc,
        Double resultScore,
        LocalDateTime completedAt) {}
