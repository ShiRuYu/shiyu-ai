package com.shiyu.ai.agent.implementation.runtime.model;

import com.shiyu.ai.agent.contract.runtime.*;
import com.shiyu.ai.kernel.context.TenantId;

import java.time.Instant;
import java.util.Objects;

/**
 * AI 应用的一个版本：图配置 JSON 的不可变快照，草稿可改、发布后冻结，
 * 归档只对草稿生效；运行始终绑定具体版本以保证可复现。
 *
 * @param id 版本标识，非空
 * @param appId 所属应用标识，非空
 * @param tenantId 所属租户，非空
 * @param version 版本号文本（如 "1"、"draft"），非空
 * @param configJson 图配置 JSON，为 null 时归一为 "{}"
 * @param status 版本状态（DRAFT/PUBLISHED/ARCHIVED），为空时归一为 "DRAFT"
 * @param createdAt 创建时间，为 null 时取当前时刻
 * @param publishedAt 发布时间，未发布为 null
 */
public record AiAppVersion(
        String id,
        String appId,
        TenantId tenantId,
        String version,
        String configJson,
        String status,
        Instant createdAt,
        Instant publishedAt) {
    public AiAppVersion {
        if (id == null || id.isBlank() || appId == null || appId.isBlank())
            throw new IllegalArgumentException("app version identity is required");
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        if (version == null || version.isBlank())
            throw new IllegalArgumentException("version is required");
        configJson = configJson == null ? "{}" : configJson;
        status = status == null || status.isBlank() ? "DRAFT" : status;
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }

    public boolean published() {
        return "PUBLISHED".equals(status);
    }
}
