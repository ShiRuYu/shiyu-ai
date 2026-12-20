package com.shiyu.ai.education.implementation.web.dto;

/**
 * 知识点推荐项：推荐服务按薄弱程度与前置关系挑选，前端展示推荐理由。
 *
 * @param knowledgeId 知识点标识
 * @param knowledgeName 知识点名称
 * @param mastery 当前综合掌握度，0-100；无能力记录时为 null
 * @param recommendType 推荐类型编码，如薄弱补强/前置补齐
 * @param reason 推荐理由文本
 * @param score 推荐分，越大越靠前
 */
public record KnowledgeRecommendResponse(
        Long knowledgeId,
        String knowledgeName,
        Double mastery,
        String recommendType,
        String reason,
        Integer score) {}
