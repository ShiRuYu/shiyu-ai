package com.shiyu.ai.governance.implementation.usage.realtime;

import com.shiyu.ai.kernel.context.TenantId;

/**
 * 用量实时推送端口：记账成功后把单次 LLM/Embedding 用量推给归属租户的在线客户端
 * （如 WebSocket 广播）；无订阅者时跳过，推送失败不影响落库结果。
 * 每条事件必须携带归属租户，订阅侧据此只投递同租户连接，禁止跨租户广播。
 */
public interface UsageRealtimePublisher {
    /**
     * 推送一次 LLM 调用用量；模型价格未配置时，费用为 {@code null}。
     *
     * @param tenantId 用量归属租户，事件只投递该租户的在线连接
     * @param platform 模型服务商标识。
     * @param model 模型标识。
     * @param promptTokens 输入 Token 数。
     * @param completionTokens 输出 Token 数。
     * @param latencyMs 调用延迟。
     * @param cost USD 费用；价格未知时为 {@code null}。
     */
    void publishUsageRecord(
            TenantId tenantId,
            String platform,
            String model,
            int promptTokens,
            int completionTokens,
            long latencyMs,
            Double cost);

    /**
     * 推送一次 Embedding 调用用量（不含费用）。
     *
     * @param tenantId 用量归属租户，事件只投递该租户的在线连接
     * @param model Embedding 模型标识。
     * @param textLength 输入文本长度。
     * @param estimatedTokens 估算的输入 Token 数。
     * @param vectorCount 生成的向量个数。
     * @param latencyMs 调用延迟（毫秒）。
     */
    void publishEmbeddingUsage(
            TenantId tenantId,
            String model,
            int textLength,
            int estimatedTokens,
            int vectorCount,
            long latencyMs);
}
