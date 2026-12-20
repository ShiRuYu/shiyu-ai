package com.shiyu.ai.education.implementation.web.dto;

import java.util.List;

/**
 * 混合推荐响应：推荐服务一次返回四类推荐榜与整体建议，前端推荐页消费。
 *
 * @param studentId 学生标识
 * @param knowledgeTop 知识点推荐榜，按推荐分降序
 * @param questionTop 题目推荐榜，按推荐分降序
 * @param resourceTop 学习资源推荐榜，按推荐分降序
 * @param reviewTop 复习题目推荐榜，按推荐分降序
 * @param overallAdvice 整体学习建议文本
 * @param generateTime 生成时间，毫秒时间戳
 */
public record HybridRecommendResponse(
        Long studentId,
        List<KnowledgeRecommendResponse> knowledgeTop,
        List<QuestionRecommendResponse> questionTop,
        List<ResourceRecommendResponse> resourceTop,
        List<QuestionRecommendResponse> reviewTop,
        String overallAdvice,
        Long generateTime) {}
