package com.shiyu.ai.agent.implementation.evaluation.model;

/**
 * 单条用例的打分结果。{@code score} 为 {@code null} 表示该指标因数据不足不可用
 * （如未提供期望引用、期望文档或实际成本），此时 {@code passed} 为 {@code false}、
 * {@code detail} 以 {@code unavailable:} 说明缺失项，不以 0 分冒充真实得分。
 */
public record EvalResult(
        String caseId, EvalMetric metric, Double score, boolean passed, String detail) {}
