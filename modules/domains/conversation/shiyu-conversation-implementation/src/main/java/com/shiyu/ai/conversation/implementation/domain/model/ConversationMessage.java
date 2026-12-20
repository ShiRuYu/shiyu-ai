package com.shiyu.ai.conversation.implementation.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * 会话消息：消息树的一个节点，parentMessageId 串成对话链，
 * contentParts 承载多模态内容，sequence 为会话内排序号。
 *
 * @param id 消息标识，非空
 * @param conversationId 所属会话标识，非空
 * @param parentMessageId 父消息标识，首条为 null
 * @param sourceMessageId 来源消息标识（重生成/幂等溯源），可为 null
 * @param role 消息角色（用户/助手/系统等），非空
 * @param contentParts 内容片段列表，为 null 时归一为空列表
 * @param toolCall 工具调用信息，为 null 时归一为空 Map
 * @param status 消息状态，非空
 * @param sequence 会话内序号
 * @param generationId 产出本消息的生成标识，用户消息为 null
 * @param createdAt 创建时间
 * @param updatedAt 更新时间
 */
public record ConversationMessage(
        String id,
        String conversationId,
        String parentMessageId,
        String sourceMessageId,
        MessageRole role,
        List<ContentPart> contentParts,
        Map<String, Object> toolCall,
        MessageStatus status,
        int sequence,
        String generationId,
        Instant createdAt,
        Instant updatedAt) {
    public ConversationMessage {
        if (id == null || id.isBlank())
            throw new IllegalArgumentException("message id is required");
        if (conversationId == null || conversationId.isBlank())
            throw new IllegalArgumentException("conversation id is required");
        if (role == null) throw new IllegalArgumentException("message role is required");
        if (status == null) throw new IllegalArgumentException("message status is required");
        contentParts = contentParts == null ? List.of() : List.copyOf(contentParts);
        toolCall = toolCall == null ? Map.of() : Map.copyOf(toolCall);
    }

    public String textContent() {
        return contentParts.stream()
                .filter(p -> "text".equals(p.type()))
                .map(ContentPart::text)
                .filter(java.util.Objects::nonNull)
                .reduce("", String::concat);
    }
}
