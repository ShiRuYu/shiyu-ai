package com.shiyu.ai.conversation.implementation.domain.chat.model;

import java.time.Instant;

/**
 * 世界书资产：用户保存的一条世界书条目及其归属，条目本体见 {@link LorebookEntry}。
 *
 * @param id 资产标识
 * @param tenantId 所属租户
 * @param ownerUserId 属主用户
 * @param entry 世界书条目，非空
 * @param createdAt 创建时间
 * @param updatedAt 更新时间
 */
public record LorebookAsset(
        String id,
        long tenantId,
        long ownerUserId,
        LorebookEntry entry,
        Instant createdAt,
        Instant updatedAt) {
    public LorebookAsset {
        if (entry == null) throw new IllegalArgumentException("lorebook entry is required");
    }
}
