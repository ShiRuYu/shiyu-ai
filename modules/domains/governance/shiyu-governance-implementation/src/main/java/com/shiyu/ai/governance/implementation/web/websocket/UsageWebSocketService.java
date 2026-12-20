package com.shiyu.ai.governance.implementation.web.websocket;

import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.governance.implementation.usage.realtime.UsageRealtimePublisher;

import lombok.extern.slf4j.Slf4j;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/**
 * 用量实时推送的 WebSocket 实现：把单次 LLM/Embedding 用量与日聚合通知序列化为
 * JSON 广播给所有在线会话；无在线会话时直接跳过，广播异常只记警告、不影响记账。
 * 本类不做组件扫描注册，唯一实例由 UsageWebSocketConfig 的 @Bean 方法创建，
 * 与处理器共用同一会话集合，避免双 Bean 注入歧义。
 */
@Slf4j
public class UsageWebSocketService implements UsageRealtimePublisher {

    /** 在线会话集合与广播通道。 */
    private final UsageWebSocketHandler handler;

    /**
     * 创建广播服务。
     *
     * @param handler 持有在线会话并执行广播的处理器。
     */
    public UsageWebSocketService(UsageWebSocketHandler handler) {
        this.handler = handler;
    }

    /** 推送单次 LLM 用量记录 */
    @Override
    public void publishUsageRecord(
            String platform,
            String model,
            int promptTokens,
            int completionTokens,
            long latencyMs,
            Double cost) {
        if (handler.getActiveSessionCount() == 0) return;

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
                        "timestamp", System.currentTimeMillis(),
                        "data", data);
        broadcastSafely(payload);
        log.debug(
                "已推送 LLM 用量记录: platform={}, model={}, totalTokens={}",
                platform,
                model,
                promptTokens + completionTokens);
    }

    /** 推送单次 Embedding 用量记录 */
    @Override
    public void publishEmbeddingUsage(
            String model, int textLength, int estimatedTokens, int vectorCount, long latencyMs) {
        if (handler.getActiveSessionCount() == 0) return;

        Map<String, Object> payload =
                Map.of(
                        "type", "EMBEDDING_USAGE_RECORD",
                        "timestamp", System.currentTimeMillis(),
                        "data",
                                Map.of(
                                        "model", model,
                                        "textLength", textLength,
                                        "estimatedTokens", estimatedTokens,
                                        "vectorCount", vectorCount,
                                        "latencyMs", latencyMs));
        broadcastSafely(payload);
        log.debug(
                "已推送 Embedding 用量记录: model={}, vectors={}, tokens≈{}",
                model,
                vectorCount,
                estimatedTokens);
    }

    /** 广播日聚合通知，载荷仅含天数与当天日期，不含聚合数据本身。 */
    public void pushDailyAggregate(int days) {
        if (handler.getActiveSessionCount() == 0) return;

        Map<String, Object> payload =
                Map.of(
                        "type", "USAGE_DAILY_AGGREGATE",
                        "timestamp", System.currentTimeMillis(),
                        "data", Map.of("days", days, "date", LocalDate.now().toString()));
        broadcastSafely(payload);
    }

    /**
     * 安全广播用量事件。
     *
     * @param payload 事件载荷。
     */
    private void broadcastSafely(Map<String, Object> payload) {
        try {
            handler.broadcast(JSONUtils.toJsonString(payload));
        } catch (RuntimeException exception) {
            log.warn(
                    "WebSocket 用量推送失败: errorType={}, errorMessageLength={}",
                    exception.getClass().getSimpleName(),
                    exception.getMessage() == null ? 0 : exception.getMessage().length());
        }
    }
}
