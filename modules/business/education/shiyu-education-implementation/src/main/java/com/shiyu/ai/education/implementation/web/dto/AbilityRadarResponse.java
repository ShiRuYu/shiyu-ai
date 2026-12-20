package com.shiyu.ai.education.implementation.web.dto;

import java.util.Map;

/**
 * 能力雷达图响应：分析服务组装、前端雷达图消费的学生单知识点能力画像。
 *
 * @param studentId 学生标识
 * @param knowledgeId 知识点标识
 * @param abilities 六维能力名到掌握度（0-100）的映射，键为布鲁姆层级名
 * @param overallMastery 六维加权综合掌握度，0-100
 */
public record AbilityRadarResponse(
        Long studentId, Long knowledgeId, Map<String, Double> abilities, Double overallMastery) {}
