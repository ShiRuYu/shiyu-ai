package com.shiyu.ai.conversation.implementation.domain.chat.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 提示词模板的一个版本：模板正文与变量 schema 的不可变快照，
 * 草稿可改、发布后冻结，生成时按变量 schema 校验填充。
 *
 * @param id 版本标识
 * @param templateId 所属模板标识
 * @param version 版本号，必须为正
 * @param status 状态，只接受 DRAFT 或 PUBLISHED
 * @param body 模板正文（含变量占位符）
 * @param variableSchema 变量名到类型/说明的映射，为 null 时归一为空 Map
 * @param testCases 模板测试用例列表，为 null 时归一为空列表
 * @param createdAt 创建时间
 * @param publishedAt 发布时间，未发布为 null
 */
public record PromptTemplateVersion(
        String id,
        String templateId,
        int version,
        String status,
        String body,
        Map<String, String> variableSchema,
        List<String> testCases,
        Instant createdAt,
        Instant publishedAt) {
    public PromptTemplateVersion {
        if (version < 1) throw new IllegalArgumentException("version must be positive");
        if (!"DRAFT".equals(status) && !"PUBLISHED".equals(status))
            throw new IllegalArgumentException("unsupported prompt status");
        variableSchema = variableSchema == null ? Map.of() : Map.copyOf(variableSchema);
        testCases = testCases == null ? List.of() : List.copyOf(testCases);
    }
}
