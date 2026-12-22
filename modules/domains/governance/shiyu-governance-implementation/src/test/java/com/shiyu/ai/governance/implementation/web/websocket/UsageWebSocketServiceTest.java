package com.shiyu.ai.governance.implementation.web.websocket;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.kernel.context.TenantId;

import org.junit.jupiter.api.Test;

/**
 * 验证用量 WebSocket 服务：三类事件载荷顶层携带 tenantId 且只广播给归属租户、
 * 该租户无在线会话或租户缺失时跳过、广播失败容忍、未知成本以 null 加显式状态发布。
 */
class UsageWebSocketServiceTest {

    private static final TenantId TENANT = new TenantId(9L);

    @Test
    void publishesAllUsagePayloadKindsWithTenantIdOnlyWhenTenantClientIsConnected() {
        UsageWebSocketHandler handler = mock(UsageWebSocketHandler.class);
        when(handler.getActiveSessionCount(TENANT.value())).thenReturn(1);
        UsageWebSocketService service = new UsageWebSocketService(handler);

        service.publishUsageRecord(TENANT, "OPENAI", "gpt", 2, 3, 9, 0.12);
        service.publishEmbeddingUsage(TENANT, "embed", 10, 4, 2, 5);
        service.pushDailyAggregate(TENANT, 7);

        verify(handler)
                .broadcast(
                        eq(TENANT.value()),
                        argThat(
                                payload ->
                                        payload.contains("\"type\":\"USAGE_RECORD\"")
                                                && payload.contains("\"tenantId\":9")));
        verify(handler)
                .broadcast(
                        eq(TENANT.value()),
                        argThat(
                                payload ->
                                        payload.contains(
                                                        "\"type\":\"EMBEDDING_USAGE_RECORD\"")
                                                && payload.contains("\"tenantId\":9")));
        verify(handler)
                .broadcast(
                        eq(TENANT.value()),
                        argThat(
                                payload ->
                                        payload.contains(
                                                        "\"type\":\"USAGE_DAILY_AGGREGATE\"")
                                                && payload.contains("\"tenantId\":9")));
    }

    @Test
    void skipsPayloadsWhenTenantHasNoSessionsOrTenantIsMissing() {
        UsageWebSocketHandler handler = mock(UsageWebSocketHandler.class);
        when(handler.getActiveSessionCount(anyLong())).thenReturn(0);
        UsageWebSocketService service = new UsageWebSocketService(handler);

        service.publishUsageRecord(TENANT, "OPENAI", "gpt", 1, 1, 1, 0.01);
        service.publishEmbeddingUsage(TENANT, "embed", 1, 1, 1, 1);
        service.pushDailyAggregate(TENANT, 1);
        // 租户缺失 fail-closed：不查询会话、不广播
        service.publishUsageRecord(null, "OPENAI", "gpt", 1, 1, 1, 0.01);
        service.publishEmbeddingUsage(null, "embed", 1, 1, 1, 1);
        service.pushDailyAggregate(null, 1);

        verify(handler, never()).broadcast(anyLong(), anyString());
    }

    @Test
    void toleratesBroadcastFailures() {
        UsageWebSocketHandler handler = mock(UsageWebSocketHandler.class);
        when(handler.getActiveSessionCount(TENANT.value())).thenReturn(1);
        doThrow(new RuntimeException("connection lost"))
                .when(handler)
                .broadcast(anyLong(), anyString());
        UsageWebSocketService service = new UsageWebSocketService(handler);

        service.publishUsageRecord(TENANT, "OPENAI", "gpt", 1, 1, 1, 0.01);
        service.publishEmbeddingUsage(TENANT, "embed", 1, 1, 1, 1);
        service.pushDailyAggregate(TENANT, 1);
    }

    @Test
    void publishesUnknownCostAsNullWithAnExplicitStatus() {
        UsageWebSocketHandler handler = mock(UsageWebSocketHandler.class);
        when(handler.getActiveSessionCount(TENANT.value())).thenReturn(1);
        UsageWebSocketService service = new UsageWebSocketService(handler);

        service.publishUsageRecord(TENANT, "DEEPSEEK", "deepseek-chat", 3, 4, 20, null);

        verify(handler)
                .broadcast(
                        eq(TENANT.value()),
                        argThat(
                                payload ->
                                        payload.contains("\"cost\":null")
                                                && payload.contains("\"costKnown\":false")));
    }
}
