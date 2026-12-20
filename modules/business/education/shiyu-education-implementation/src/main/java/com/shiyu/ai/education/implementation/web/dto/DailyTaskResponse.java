package com.shiyu.ai.education.implementation.web.dto;

/**
 * 每日学习任务响应：学习计划按日拆分的任务项，嵌在 StudyPlanResponse 中返回。
 *
 * @param id 计划项标识
 * @param knowledgeId 目标知识点标识
 * @param knowledgeName 知识点名称，组装时回填
 * @param planDate 计划日期，yyyy-MM-dd 字符串
 * @param status 状态编码
 * @param statusDesc 状态中文描述，前端直接展示
 * @param orderNo 当日任务排序号
 */
public record DailyTaskResponse(
        Long id,
        Long knowledgeId,
        String knowledgeName,
        String planDate,
        Integer status,
        String statusDesc,
        Integer orderNo) {}
