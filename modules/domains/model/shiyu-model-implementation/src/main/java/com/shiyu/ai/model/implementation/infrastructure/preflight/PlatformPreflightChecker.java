package com.shiyu.ai.model.implementation.infrastructure.preflight;

import com.shiyu.ai.model.contract.model.ChatErrorCode;
import com.shiyu.ai.model.implementation.infrastructure.port.ModelAdapter;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 对话前平台预检：生成调用前对目标平台做轻量连通性探活，不可用快速失败。
 *
 * <p>探活结果按「租户 + 平台 + 连接指纹」短 TTL 缓存（成功 30 秒、失败 5 秒），
 * 避免每次对话都探活增加延迟，也避免平台宕机时 Agent 循环反复等超时；
 * 平台配置变更后指纹变化，缓存自然失效。预检失败抛
 * {@link PlatformUnavailableException}，message 可直接返回前端展示；
 * 预检本身不产生用量事件、不计配额。
 *
 * <p>可经配置关闭或调整：{@code shiyu.ai.preflight.enabled}（默认 true）、
 * {@code shiyu.ai.preflight.timeout-ms}（默认 3000）、
 * {@code shiyu.ai.preflight.cache-ttl-ms}（默认 30000）。
 */
@Slf4j
@Service
public class PlatformPreflightChecker {

    /** 失败结果缓存时长：短于成功缓存，平台恢复后尽快放行。 */
    static final Duration FAILURE_CACHE_TTL = Duration.ofSeconds(5);

    private final boolean enabled;
    private final Duration timeout;
    private final Duration cacheTtl;
    private final Clock clock;
    private final ConcurrentMap<String, CachedResult> cache = new ConcurrentHashMap<>();

    private record CachedResult(PlatformProbeResult result, Instant expiresAt) {}

    /**
     * 按配置装配预检器。
     *
     * @param enabled 是否启用预检
     * @param timeoutMs 单次探活超时毫秒
     * @param cacheTtlMs 成功结果缓存毫秒
     */
    @Autowired
    public PlatformPreflightChecker(
            @Value("${shiyu.ai.preflight.enabled:true}") boolean enabled,
            @Value("${shiyu.ai.preflight.timeout-ms:3000}") long timeoutMs,
            @Value("${shiyu.ai.preflight.cache-ttl-ms:30000}") long cacheTtlMs) {
        this(enabled, Duration.ofMillis(timeoutMs), Duration.ofMillis(cacheTtlMs), Clock.systemUTC());
    }

    /** 以默认参数（启用、3 秒超时、30 秒缓存）装配，供手工构造与测试使用。 */
    public PlatformPreflightChecker() {
        this(true, Duration.ofSeconds(3), Duration.ofSeconds(30), Clock.systemUTC());
    }

    PlatformPreflightChecker(boolean enabled, Duration timeout, Duration cacheTtl, Clock clock) {
        this.enabled = enabled;
        this.timeout = timeout;
        this.cacheTtl = cacheTtl;
        this.clock = clock;
    }

    /**
     * 预检目标平台：可达直接返回，不可用抛快速失败异常。
     *
     * @param adapter 目标平台适配器
     * @param tenantId 请求租户，用于隔离不同租户同名平台的缓存
     * @throws PlatformUnavailableException 平台未配置或探活失败时抛出，
     *     message 含平台名与失败原因，可直接返回前端
     */
    public void requireAvailable(ModelAdapter adapter, long tenantId) {
        if (!enabled || adapter == null) return;
        String platform = adapter.getPlatformType();
        if (!adapter.isAvailable()) {
            throw new PlatformUnavailableException(
                    platform, "平台未配置凭据或地址，请先在平台管理中完成配置",
                    ChatErrorCode.CONFIG_MISSING);
        }
        String key = tenantId + ":" + platform + ":" + adapter.probeFingerprint();
        Instant now = clock.instant();
        CachedResult cached = cache.get(key);
        PlatformProbeResult result;
        if (cached != null && now.isBefore(cached.expiresAt())) {
            result = cached.result();
        } else {
            result = adapter.probeConnectivity(timeout);
            if (result == null) result = PlatformProbeResult.ok();
            Duration ttl = result.reachable() ? cacheTtl : FAILURE_CACHE_TTL;
            cache.put(key, new CachedResult(result, now.plus(ttl)));
        }
        if (!result.reachable()) {
            log.warn(
                    "平台预检失败 platform={} tenantId={} errorCode={} reason={}",
                    platform,
                    tenantId,
                    result.errorCode(),
                    result.reason());
            throw new PlatformUnavailableException(platform, result.reason(), result.errorCode());
        }
    }
}
