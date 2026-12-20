package com.shiyu.ai.education.implementation.web.dto;

/**
 * 学习资源推荐项：推荐服务按薄弱知识点匹配资源，前端展示推荐理由。
 *
 * @param resourceId 资源标识
 * @param title 资源标题
 * @param type 资源类型编码，如视频/文档
 * @param knowledgeId 关联知识点标识
 * @param knowledgeName 知识点名称
 * @param recommendType 推荐类型编码
 * @param reason 推荐理由文本
 * @param score 推荐分，越大越靠前
 */
public record ResourceRecommendResponse(
        Long resourceId,
        String title,
        String type,
        Long knowledgeId,
        String knowledgeName,
        String recommendType,
        String reason,
        Integer score) {}
