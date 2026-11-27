package com.shiyu.ai.memory.implementation.domain.magma.port;

import com.shiyu.ai.kernel.context.TenantId;

import java.util.Objects;

/**
 * 一次记忆读取鉴权的完整上下文：请求方身份 + 被读事件的坐标。
 *
 * <p>策略只需要这个对象就能表达“同租户同所有者放行”：请求方租户与事件租户、
 * 请求方主体与事件主体都在这里。请求方主体可能为空——例如平台管理员未指定
 * 主体、或调用链上没有主体概念——此时按“主体未知”处理，默认策略拒绝，
 * 只有调用方显式给出主体时才可能放行。
 */
public record MemoryAccessRequest(
        TenantId requesterTenantId,
        String requesterSubjectType,
        String requesterSubjectId,
        TenantId eventTenantId,
        String namespace,
        String eventSubjectType,
        String eventSubjectId,
        String sourceType,
        String sourceId) {
    public MemoryAccessRequest {
        Objects.requireNonNull(requesterTenantId, "requesterTenantId is required");
    }
}
