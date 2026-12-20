package com.shiyu.ai.common.vector.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Getter;
import lombok.Setter;

/**
 * 新版向量配置 {@code shiyu.infrastructure.vector.*}：目前只有 provider 一项，
 * 非空时优先于 legacy 的 {@code shiyu.vector-store.type}（见 {@link #resolveProvider(String)}）。
 */
@ConfigurationProperties(prefix = "shiyu.infrastructure.vector")
@Getter
@Setter
public class VectorInfrastructureProperties {

    /** 向量后端类型（inmemory/jvector/pgvector）；为空时沿用 {@code shiyu.vector-store.type}。 */
    private String provider;

    /**
     * 解析最终生效的向量 provider。
     *
     * <p>优先级是明确的：{@code shiyu.infrastructure.vector.provider} 非空时胜出，否则沿用 legacy 的
     * {@code shiyu.vector-store.type}。两个来源都配了不同值时，以 infrastructure 的为准，装配时
     * {@code VectorStoreAutoConfiguration} 会记一条 WARN 日志，不再静默覆盖。
     *
     * @param legacyType 旧配置 {@code shiyu.vector-store.type} 的取值。
     * @return 最终生效的 provider；两个来源都未配置时返回 {@code legacyType} 本身（可能为 null）。
     */
    public String resolveProvider(String legacyType) {
        return provider == null || provider.isBlank() ? legacyType : provider.trim();
    }
}
