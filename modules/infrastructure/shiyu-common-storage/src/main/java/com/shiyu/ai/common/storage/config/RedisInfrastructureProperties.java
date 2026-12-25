package com.shiyu.ai.common.storage.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Getter;
import lombok.Setter;

import java.util.Locale;

/**
 * Redis 基础设施配置（shiyu.infrastructure.redis）：provider=disabled 时租约/限流/幂等走本地实现，=redis 时走 Redis 实现。
 */
@ConfigurationProperties(prefix = "shiyu.infrastructure.redis")
@Getter
@Setter
public class RedisInfrastructureProperties {

    /**
     * provider 取值：disabled（默认，本地实现）或 redis。
     */
    private String provider = "disabled";
    /**
     * Redis 连接 URL，如 redis://127.0.0.1:6379/0；provider=redis 时必填。
     * 支持 userInfo 带 username/password（redis://user:pass@host:6379/0）、
     * rediss:// 启用 TLS、?timeout=5s 设置命令超时。
     */
    private String url = "redis://127.0.0.1:6379/0";
    /**
     * Redis 密码，无密码时留空；非空时优先于 URL userInfo 中的密码，留空则用 URL 密码。
     */
    private String password;
    /**
     * 所有 Redis key 的统一前缀，默认 shiyu，避免与同库其他应用撞键。
     */
    private String keyPrefix = "shiyu";

    /**
     * 归一化 provider 取值：去空白、转小写，未配置或空白时视为 disabled。
     * 校验与装配两边共用这一个方法，避免“校验认 Redis、装配只认 redis”的分叉。
     *
     * @param provider 原始配置值。
     *
     * @return 归一化后的 provider 取值。
     */
    public static String normalizeProvider(String provider) {
        return provider == null || provider.isBlank()
                ? "disabled"
                : provider.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 本实例 provider 的归一化取值（去空白、转小写、空视为 disabled）。
     *
     * @return 归一化后的 provider
     */
    public String normalizedProvider() {
        return normalizeProvider(provider);
    }

    /**
     * 启动校验：provider 只允许 disabled/redis，选 redis 时 url 必填；不满足抛 IllegalStateException 阻止启动。
     */
    public void validate() {
        String selected = normalizedProvider();
        if (!"disabled".equals(selected) && !"redis".equals(selected)) {
            throw new IllegalStateException(
                    "Unsupported Redis provider: " + selected + "; expected disabled or redis");
        }
        if ("redis".equals(selected) && (url == null || url.isBlank())) {
            throw new IllegalStateException(
                    "Redis provider requires shiyu.infrastructure.redis.url");
        }
    }

    /**
     * 拼带前缀的 Redis key：keyPrefix 与各非空 part 以冒号连接，空白 part 跳过。
     *
     * @param parts key 分段，如用途、租户、业务键
     *
     * @return 完整 Redis key
     */
    public String key(String... parts) {
        String prefix = keyPrefix == null || keyPrefix.isBlank() ? "shiyu" : keyPrefix.trim();
        StringBuilder key = new StringBuilder(prefix);
        for (String part : parts) {
            if (part != null && !part.isBlank()) key.append(':').append(part);
        }
        return key.toString();
    }
}
