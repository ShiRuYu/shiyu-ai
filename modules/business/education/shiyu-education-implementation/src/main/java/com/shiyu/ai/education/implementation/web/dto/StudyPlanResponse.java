package com.shiyu.ai.education.implementation.web.dto;

import com.shiyu.ai.education.implementation.domain.model.StudyPlanBO;

import io.github.linpeilie.annotations.AutoMapper;

import java.util.List;

/**
 * 学习计划响应：计划详情含每日任务项，由 StudyPlanBO 经 AutoMapper 映射，
 * items 由服务层组装回填。
 *
 * @param id 计划标识
 * @param studentId 学生标识
 * @param name 计划名称
 * @param startDate 开始日期，yyyy-MM-dd 字符串
 * @param endDate 结束日期，yyyy-MM-dd 字符串
 * @param status 状态编码
 * @param statusDesc 状态中文描述，前端直接展示
 * @param totalItems 任务项总数
 * @param completedItems 已完成任务项数
 * @param items 每日任务项列表，列表接口可为 null
 */
@AutoMapper(target = StudyPlanBO.class)
public record StudyPlanResponse(
        Long id,
        Long studentId,
        String name,
        String startDate,
        String endDate,
        Integer status,
        String statusDesc,
        Integer totalItems,
        Integer completedItems,
        List<DailyTaskResponse> items) {}
