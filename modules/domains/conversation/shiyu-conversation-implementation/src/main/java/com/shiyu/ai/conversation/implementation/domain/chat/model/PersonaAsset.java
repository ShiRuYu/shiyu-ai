package com.shiyu.ai.conversation.implementation.domain.chat.model;

import java.time.Instant;

/**
 * 人设资产：用户保存的一个 Persona 及其归属，人设本体见 {@link Persona}。
 *
 * @param id 资产标识
 * @param tenantId 所属租户
 * @param ownerUserId 属主用户
 * @param persona 人设内容，非空
 * @param createdAt 创建时间
 * @param updatedAt 更新时间
 */
public record PersonaAsset(
        String id,
        long tenantId,
        long ownerUserId,
        Persona persona,
        Instant createdAt,
        Instant updatedAt) {
    public PersonaAsset {
        if (persona == null) throw new IllegalArgumentException("persona is required");
    }
}
