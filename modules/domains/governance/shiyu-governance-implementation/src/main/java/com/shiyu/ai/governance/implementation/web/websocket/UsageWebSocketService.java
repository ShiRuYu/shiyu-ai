package com.shiyu.ai.governance.implementation.web.websocket;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.governance.implementation.usage.realtime.UsageRealtimePublisher;
import com.shiyu.ai.kernel.context.TenantId;

import lombok.extern.slf4j.Slf4j;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/**
 * 用量实时推送的 WebSocket 实现：把单次 LLM/Embedding 用量与日聚合通知序列化为
 * JSON，只广播给事件归属租户的在线会话（载荷顶层携带 tenantId）；该租户无在线
 * 会话时直接跳过，广播异常只记警告、不影响记账。本类不做组件扫描注册，唯一实例
 * 由 UsageWebSocketConfig 的 @Bean 方法创建，与处理器共用同一会话集合，避免双
 * Bean 注入歧义。
 */
@Slf4j
public class UsageWebSocketService implements UsageRealtimePublisher {

    /** 在线会话集合与按租户广播通道。 */
    private final UsageWebSocketHandler handler;

    /**
     * 创建广播服务。
     *
     * @param handler 持有在线会话并执行按租户广播的处理器。
     */
    public UsageWebSocketService(UsageWebSocketHandler handler) {
        this.handler = handler;
    }

    /** 推送单次 LLM 用量记录，只投递归属租户的在线会话。 */
    @Override
    public void publishUsageRecord(
            TenantId tenantId,
            String platform,
            String model,
            int promptTokens,
            int completionTokens,
            long latencyMs,
            Double cost) {
        if (!hasTenantSessions(tenantId)) return;

        Map<String, Object> data = new HashMap<>();
        data.put("platform", platform);
        data.put("model", model);
        data.put("promptTokens", promptTokens);
        data.put("completionTokens", completionTokens);
        data.put("totalTokens", promptTokens + completionTokens);
        data.put("latencyMs", latencyMs);
        data.put("cost", cost);
        data.put("costKnown", cost != null);
        Map<String, Object> payload =
                Map.of(
                        "type", "USAGE_RECORD",
                        "tenantId", tenantId.value(),
                        "timestamp", System.currentTimeMillis(),
                        "data", data);
        broadcastSafely(tenantId, payload);
        log.debug(
                "已推送 LLM 用量记录: tenantId={}, platform={}, model={}, totalTokens={}",
                tenantId.value(),
                platform,
                model,
                promptTokens + completionTokens);
    }

    /** 推送单次 Embedding 用量记录，只投递归属租户的在线会话。 */
    @Override
    public void publishEmbeddingUsage(
            TenantId tenantId,
            String model,
            int textLength,
            int estimatedTokens,
            int vectorCount,
            long latencyMs) {
        if (!hasTenantSessions(tenantId)) return;

        Map<String, Object> payload =
                Map.of(
                        "type", "EMBEDDING_USAGE_RECORD",
                        "tenantId", tenantId.value(),
                        "timestamp", System.currentTimeMillis(),
                        "data",
                                Map.of(
                                        "model", model,
                                        "textLength", textLength,
                                        "estimatedTokens", estimatedTokens,
                                        "vectorCount", vectorCount,
                                        "latencyMs", latencyMs));
        broadcastSafely(tenantId, payload);
        log.debug(
                "已推送 Embedding 用量记录: tenantId={}, model={}, vectors={}, tokens≈{}",
                tenantId.value(),
                model,
                vectorCount,
                estimatedTokens);
    }

    /**
     * 广播日聚合通知给指定租户的在线会话，载荷仅含天数与当天日期，不含聚合数据本身。
     * 当前无生产调用方；保留租户参数保证日后接入时仍按租户投递，不退化为全量广播。
     *
     * @param tenantId 通知归属租户，只投递该租户的在线会话
     * @param days 聚合天数
     */
    public void pushDailyAggregate(TenantId tenantId, int days) {
        if (!hasTenantSessions(tenantId)) return;

        Map<String, Object> payload =
                Map.of(
                        "type", "USAGE_DAILY_AGGREGATE",
                        "tenantId", tenantId.value(),
                        "timestamp", System.currentTimeMillis(),
                        "data", Map.of("days", days, "date", LocalDate.now().toString()));
        broadcastSafely(tenantId, payload);
    }

    /**
     * 判断事件租户是否有效且有在线订阅者；租户为空时记录警告并跳过
     * （fail-closed，不退化为全量广播）。
     *
     * @param tenantId 事件归属租户
     * @return 租户非空且该租户有在线会话时为 true
     */
    private boolean hasTenantSessions(TenantId tenantId) {
        if (tenantId == null) {
            log.warn("WebSocket 用量事件缺少租户，已跳过推送（不做全量广播）");
            return false;
        }
        return handler.getActiveSessionCount(tenantId.value()) > 0;
    }

    /**
     * 安全地把用量事件广播给归属租户的在线会话。
     *
     * @param tenantId 事件归属租户。
     * @param payload 事件载荷，顶层已携带 tenantId。
     */
    private void broadcastSafely(TenantId tenantId, Map<String, Object> payload) {
        try {
            handler.broadcast(tenantId.value(), JSONUtils.toJsonString(payload));
        } catch (RuntimeException exception) {
            log.warn(
                    "WebSocket 用量推送失败: payloadType={}, tenantId={}, activeSessions={}",
                    payload.get("type"),
                    tenantId.value(),
                    handler.getActiveSessionCount(tenantId.value()),
                    exception);
        }
    }
}
