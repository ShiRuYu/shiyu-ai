package com.shiyu.ai.education.implementation.web.dto;

/**
 * 完成复习任务请求：前端提交复习结果，复习服务据此结算任务并更新掌握度。
 *
 * @param studentId 学生标识，须与任务归属一致并通过学生访问守卫
 * @param resultScore 本次复习得分，可为 null 表示未评分完成
 */
public record CompleteReviewRequest(Long studentId, Double resultScore) {}
