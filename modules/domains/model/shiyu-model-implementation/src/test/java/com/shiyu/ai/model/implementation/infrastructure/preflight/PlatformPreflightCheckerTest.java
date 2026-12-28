package com.shiyu.ai.model.implementation.infrastructure.preflight;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.shiyu.ai.model.contract.model.ChatErrorCode;
import com.shiyu.ai.model.implementation.infrastructure.port.ModelAdapter;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证对话前预检：未配置快速失败、探活失败带平台名与原因、成功结果短 TTL 缓存、
 * 失败短缓存、租户隔离与禁用开关。
 */
class PlatformPreflightCheckerTest {

    private static final class MutableClock extends Clock {
        private final AtomicReference<Instant> now =
                new AtomicReference<>(Instant.parse("2026-12-28T00:00:00Z"));

        void advance(Duration duration) {
            now.updateAndGet(value -> value.plus(duration));
        }

        @Override
        public Instant instant() {
            return now.get();
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private ModelAdapter adapter(boolean available, PlatformProbeResult probe) {
        ModelAdapter adapter = mock(ModelAdapter.class);
        when(adapter.getPlatformType()).thenReturn("OLLAMA");
        when(adapter.isAvailable()).thenReturn(available);
        when(adapter.probeConnectivity(any())).thenReturn(probe);
        when(adapter.probeFingerprint()).thenReturn("http://localhost:11434");
        return adapter;
    }

    @Test
    void unconfiguredPlatformFailsFastWithDisplayableMessage() {
        PlatformPreflightChecker checker = new PlatformPreflightChecker();
        PlatformUnavailableException ex =
                assertThrows(
                        PlatformUnavailableException.class,
                        () -> checker.requireAvailable(adapter(false, null), 7));
        assertEquals(ChatErrorCode.CONFIG_MISSING, ex.getErrorCode());
        assertTrue(ex.getMessage().contains("OLLAMA"));
        assertTrue(ex.getMessage().contains("未配置"));
    }

    @Test
    void probeFailureCarriesPlatformReasonAndCode() {
        PlatformPreflightChecker checker = new PlatformPreflightChecker();
        ModelAdapter adapter =
                adapter(
                        true,
                        PlatformProbeResult.failed(
                                "连接被拒绝，服务未启动或地址错误",
                                ChatErrorCode.UPSTREAM_UNAVAILABLE));
        PlatformUnavailableException ex =
                assertThrows(
                        PlatformUnavailableException.class,
                        () -> checker.requireAvailable(adapter, 7));
        assertEquals("平台 OLLAMA 不可用：连接被拒绝，服务未启动或地址错误", ex.getMessage());
        assertEquals(ChatErrorCode.UPSTREAM_UNAVAILABLE, ex.getErrorCode());
    }

    @Test
    void successResultCachedWithinTtlAndPerTenant() {
        MutableClock clock = new MutableClock();
        PlatformPreflightChecker checker =
                new PlatformPreflightChecker(
                        true, Duration.ofSeconds(3), Duration.ofSeconds(30), clock);
        ModelAdapter adapter = adapter(true, PlatformProbeResult.ok());

        checker.requireAvailable(adapter, 7);
        checker.requireAvailable(adapter, 7);
        verify(adapter, times(1)).probeConnectivity(any());

        checker.requireAvailable(adapter, 8);
        verify(adapter, times(2)).probeConnectivity(any());

        clock.advance(Duration.ofSeconds(31));
        checker.requireAvailable(adapter, 7);
        verify(adapter, times(3)).probeConnectivity(any());
    }

    @Test
    void failureResultCachedBriefly() {
        MutableClock clock = new MutableClock();
        PlatformPreflightChecker checker =
                new PlatformPreflightChecker(
                        true, Duration.ofSeconds(3), Duration.ofSeconds(30), clock);
        ModelAdapter adapter =
                adapter(
                        true,
                        PlatformProbeResult.failed("连接超时", ChatErrorCode.UPSTREAM_TIMEOUT));

        assertThrows(
                PlatformUnavailableException.class, () -> checker.requireAvailable(adapter, 7));
        assertThrows(
                PlatformUnavailableException.class, () -> checker.requireAvailable(adapter, 7));
        verify(adapter, times(1)).probeConnectivity(any());

        clock.advance(Duration.ofSeconds(6));
        assertThrows(
                PlatformUnavailableException.class, () -> checker.requireAvailable(adapter, 7));
        verify(adapter, times(2)).probeConnectivity(any());
    }

    @Test
    void disabledCheckerSkipsProbe() {
        PlatformPreflightChecker checker =
                new PlatformPreflightChecker(
                        false,
                        Duration.ofSeconds(3),
                        Duration.ofSeconds(30),
                        Clock.systemUTC());
        ModelAdapter adapter = adapter(false, null);
        assertDoesNotThrow(() -> checker.requireAvailable(adapter, 7));
        verify(adapter, never()).probeConnectivity(any());
    }
}
