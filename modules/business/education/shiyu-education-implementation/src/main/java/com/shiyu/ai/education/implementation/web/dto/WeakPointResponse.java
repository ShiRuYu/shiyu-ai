package com.shiyu.ai.education.implementation.web.dto;

/**
 * 薄弱知识点项：分析服务按综合掌握度升序挑选，前端薄弱点列表消费。
 *
 * @param knowledgeId 知识点标识
 * @param knowledgeName 知识点名称
 * @param mastery 当前综合掌握度，0-100
 */
public record WeakPointResponse(Long knowledgeId, String knowledgeName, Double mastery) {}
