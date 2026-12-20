package com.shiyu.ai.conversation.implementation.domain.model;

import java.time.Instant;

/**
 * 会话：消息树的容器，activeLeafMessageId 指向当前分支的叶子消息，
 * 分支/重生成通过 parent 链形成消息树而非覆盖历史；version 作乐观锁。
 *
 * @param id 会话标识，非空
 * @param tenantId 所属租户
 * @param ownerUserId 属主用户
 * @param sceneType 场景类型（如单聊/群聊），非空
 * @param title 会话标题，可为 null
 * @param status 会话状态，非空（软删为 DELETED，消息查询据此过滤）
 * @param parentConversationId 父会话标识，分支会话才有，可为 null
 * @param branchFromMessageId 分支起点消息标识，可为 null
 * @param activeLeafMessageId 当前活跃分支叶子消息标识，空会话为 null
 * @param rollingSummary 滚动摘要（长会话压缩上下文），可为 null
 * @param platform 默认模型平台代码，可为 null
 * @param model 默认模型名，可为 null
 * @param version 乐观锁版本
 * @param createdAt 创建时间
 * @param updatedAt 更新时间
 */
public record Conversation(
        String id,
        long tenantId,
        long ownerUserId,
        String sceneType,
        String title,
        ConversationStatus status,
        String parentConversationId,
        String branchFromMessageId,
        String activeLeafMessageId,
        String rollingSummary,
        String platform,
        String model,
        long version,
        Instant createdAt,
        Instant updatedAt) {
    public Conversation {
        if (id == null || id.isBlank())
            throw new IllegalArgumentException("conversation id is required");
        if (sceneType == null || sceneType.isBlank())
            throw new IllegalArgumentException("sceneType is required");
        if (status == null) throw new IllegalArgumentException("status is required");
    }
}
