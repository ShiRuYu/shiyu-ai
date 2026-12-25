package com.shiyu.ai.agent.contract.runtime;

import com.shiyu.ai.kernel.text.TokenEstimator;

import java.time.Instant;
import java.util.List;

/**
 * 一条召回的上下文片段：知识检索/记忆检索的统一结果单元，注入模型上下文前
 * 经访问策略校验（accessScope 与租户/命名空间匹配才放行）。
 *
 * @param sourceType 来源类型（如 knowledge、memory），非空
 * @param sourceId 来源记录标识，非空
 * @param version 来源版本，可为 null
 * @param content 片段正文，为 null 时归一为空串
 * @param score 相关性分数，越大越相关
 * @param citation 引用出处，可为 null
 * @param relationPath 关系路径（图扩展召回时经过的关系链），为 null 时归一为空列表
 * @param accessScope 访问范围标签，为 null 时归一为 "subject"
 * @param tokenCount 片段 token 数，非正时按 TokenEstimator 中文感知口径估算（中文约 1.5 字 1 token，其他约 4 字符 1 token）
 * @param createdAt 来源创建时间，为 null 时取当前时刻
 */
public record ContextItem(
        String sourceType,
        String sourceId,
        String version,
        String content,
        double score,
        ContextCitation citation,
        List<String> relationPath,
        String accessScope,
        int tokenCount,
        Instant createdAt) {
    public ContextItem(
            String sourceType,
            String sourceId,
            String content,
            double score,
            ContextCitation citation,
            List<String> relationPath,
            String accessScope,
            Instant createdAt) {
        this(
                sourceType,
                sourceId,
                null,
                content,
                score,
                citation,
                relationPath,
                accessScope,
                estimateTokens(content),
                createdAt);
    }

    public ContextItem {
        if (sourceType == null || sourceType.isBlank() || sourceId == null || sourceId.isBlank())
            throw new IllegalArgumentException("context source is required");
        content = content == null ? "" : content;
        relationPath = relationPath == null ? List.of() : List.copyOf(relationPath);
        accessScope = accessScope == null ? "subject" : accessScope;
        tokenCount = tokenCount <= 0 ? estimateTokens(content) : tokenCount;
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }

    private static int estimateTokens(String value) {
        return Math.max(1, TokenEstimator.estimateTokens(value));
    }
}
