package com.shiyu.ai.tooling.implementation.plugin.security;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 可信发布者白名单：条目为发布者公钥 Base64 或其 SHA-256 指纹，匹配大小写不敏感；
 * 供插件市场发布与目录加载校验签名者是否受信。
 */
public class TrustedPublisherRegistry {
    /**
     * 受信任发布者公钥集合，插件签名须由其中之一签发。
     */
    private final Set<String> trusted;

    /**
     * {@code TrustedPublisherRegistry} 创建并初始化当前类型实例。
     */
    public TrustedPublisherRegistry() {
        this(System.getProperty("shiyu.plugin.trusted-publishers", ""));
    }

    /**
     * 用逗号分隔的信任列表创建注册表：每项为发布者公钥 Base64 或其 SHA-256 指纹。
     *
     * @param configured 信任列表配置。
     */
    public TrustedPublisherRegistry(String configured) {
        trusted =
                Arrays.stream((configured == null ? "" : configured).split(","))
                        .map(String::trim)
                        .filter(value -> !value.isBlank())
                        .map(String::toLowerCase)
                        .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * 判断发布者是否可信：公钥本身或其 SHA-256 指纹任一命中白名单即为可信。
     *
     * @param publisherKeyBase64 发布者公钥（Base64）
     * @return 可信返回 true；公钥为空白或未命中返回 false
     */
    public boolean isTrusted(String publisherKeyBase64) {
        if (publisherKeyBase64 == null || publisherKeyBase64.isBlank()) return false;
        String normalized = publisherKeyBase64.trim().toLowerCase();
        return trusted.contains(normalized)
                || trusted.contains(PluginSignatureVerifier.fingerprint(publisherKeyBase64));
    }

    /**
     * 白名单是否已配置。
     *
     * @return 至少配置了一个可信发布者时返回 true
     */
    public boolean isConfigured() {
        return !trusted.isEmpty();
    }
}
