package com.shiyu.ai.conversation.implementation.domain.chat.model;

import java.time.Instant;

/**
 * 群聊资产：用户保存的一个群聊定义及其归属，群聊本体见 {@link GroupChat}。
 *
 * @param id 资产标识
 * @param tenantId 所属租户
 * @param ownerUserId 属主用户
 * @param group 群聊定义
 * @param createdAt 创建时间
 * @param updatedAt 更新时间
 */
public record GroupChatAsset(
        String id,
        long tenantId,
        long ownerUserId,
        GroupChat group,
        Instant createdAt,
        Instant updatedAt) {}
