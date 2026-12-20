package com.shiyu.ai.conversation.implementation.domain.chat.model;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * 角色卡资产：用户保存的一张角色卡及其归属与可见性，
 * pngData 为角色卡 PNG 原图（导入/导出用），进出均防御性拷贝防外部篡改。
 *
 * @param id 资产标识
 * @param tenantId 所属租户
 * @param ownerUserId 属主用户
 * @param card 角色卡内容，非空
 * @param visibility 可见性（PRIVATE/PUBLIC/TENANT），为空归一为 PRIVATE，非法值拒绝
 * @param pngData 角色卡 PNG 字节，可为 null
 * @param createdAt 创建时间
 * @param updatedAt 更新时间
 */
public record CharacterAsset(
        String id,
        long tenantId,
        long ownerUserId,
        CharacterCardV2 card,
        String visibility,
        byte[] pngData,
        Instant createdAt,
        Instant updatedAt) {
    public CharacterAsset(
            String id,
            long tenantId,
            long ownerUserId,
            CharacterCardV2 card,
            String visibility,
            Instant createdAt,
            Instant updatedAt) {
        this(id, tenantId, ownerUserId, card, visibility, null, createdAt, updatedAt);
    }

    public CharacterAsset {
        if (card == null) throw new IllegalArgumentException("character card is required");
        visibility =
                visibility == null || visibility.isBlank()
                        ? "PRIVATE"
                        : visibility.toUpperCase(Locale.ROOT);
        if (!List.of("PRIVATE", "PUBLIC", "TENANT").contains(visibility))
            throw new IllegalArgumentException("unsupported character visibility");
        pngData = pngData == null ? null : pngData.clone();
    }

    @Override
    public byte[] pngData() {
        return pngData == null ? null : pngData.clone();
    }
}
