package com.shiyu.ai.agent.implementation.runtime.model;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import java.time.Instant;
import java.util.Objects;

/**
 * AI 应用：一个可发布运行的 Agent 应用的身份与当前发布指针，
 * 具体图配置在 {@link AiAppVersion} 中版本化管理。
 *
 * @param id 应用标识，非空
 * @param tenantId 所属租户，非空
 * @param ownerUserId 属主用户，非空
 * @param name 应用名称，非空
 * @param description 应用说明，可为 null
 * @param status 应用状态，为空时归一为 "ACTIVE"
 * @param publishedVersionId 当前已发布版本标识，未发布为 null
 * @param createdAt 创建时间，为 null 时取当前时刻
 * @param updatedAt 更新时间，为 null 时取创建时间
 */
public record AiApp(
        String id,
        TenantId tenantId,
        UserId ownerUserId,
        String name,
        String description,
        String status,
        String publishedVersionId,
        Instant createdAt,
        Instant updatedAt) {
    public AiApp {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("app id is required");
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        Objects.requireNonNull(ownerUserId, "ownerUserId must not be null");
        if (name == null || name.isBlank())
            throw new IllegalArgumentException("app name is required");
        status = status == null || status.isBlank() ? "ACTIVE" : status;
        createdAt = createdAt == null ? Instant.now() : createdAt;
        updatedAt = updatedAt == null ? createdAt : updatedAt;
    }
}
