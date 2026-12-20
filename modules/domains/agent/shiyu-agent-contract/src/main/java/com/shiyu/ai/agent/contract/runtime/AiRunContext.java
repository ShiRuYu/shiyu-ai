package com.shiyu.ai.agent.contract.runtime;

import com.shiyu.ai.kernel.context.TenantId;

import java.util.Map;

/**
 * 创建 AI 运行时传入的归属上下文：标识这次运行属于哪个租户、用户与应用，
 * 以及与会话/生成/执行的关联，供运行记录落库与事件归因。
 *
 * @param tenantId 所属租户，必须为正
 * @param ownerUserId 发起用户标识，必须为正
 * @param appId 关联 AI 应用标识，可为 null
 * @param appVersionId 关联应用版本标识，可为 null
 * @param conversationId 关联会话标识，可为 null
 * @param generationId 关联生成标识，可为 null
 * @param executionId 关联 Agent 执行标识，可为 null
 * @param traceId 链路追踪标识，可为 null
 * @param attributes 附加属性键值对，为 null 时归一为空 Map，防御性拷贝
 */
public record AiRunContext(
        TenantId tenantId,
        long ownerUserId,
        String appId,
        String appVersionId,
        String conversationId,
        String generationId,
        String executionId,
        String traceId,
        Map<String, String> attributes) {
    public AiRunContext {
        if (tenantId == null || tenantId.value() <= 0 || ownerUserId <= 0) {
            throw new IllegalArgumentException("tenant and owner are required");
        }
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
    }
}
