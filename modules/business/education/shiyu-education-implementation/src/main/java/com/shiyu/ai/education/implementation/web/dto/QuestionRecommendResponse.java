package com.shiyu.ai.education.implementation.web.dto;

/**
 * 题目推荐项：推荐服务按掌握度匹配难度挑选，前端展示并可直接进入练习。
 *
 * @param questionId 题目标识
 * @param title 题干
 * @param type 题型编码（QuestionType）
 * @param difficulty 难度等级
 * @param knowledgeId 所属知识点标识
 * @param knowledgeName 知识点名称
 * @param recommendType 推荐类型编码
 * @param reason 推荐理由文本
 * @param score 推荐分，越大越靠前
 */
public record QuestionRecommendResponse(
        Long questionId,
        String title,
        String type,
        Integer difficulty,
        Long knowledgeId,
        String knowledgeName,
        String recommendType,
        String reason,
        Integer score) {}
