package com.shiyu.ai.common.vector.config;

import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.api.VectorStoreProvider;
import com.shiyu.ai.common.vector.model.VectorStoreOptions;

import lombok.extern.slf4j.Slf4j;

import org.springframework.core.env.Environment;

import java.util.Locale;
import java.util.Set;

/**
 * 向量 provider 类型的统一解析与校验，供各实现模块的自动配置共用。
 *
 * <p>优先级：{@code shiyu.infrastructure.vector.provider} 非空时胜出，否则沿用 legacy 的
 * {@code shiyu.vector-store.type}（缺省 {@code inmemory}）。两个来源都配了不同值时记 WARN，
 * 不静默覆盖；非法值在装配期立即失败并指明配置源。
 */
@Slf4j
public final class VectorProviderResolver {

    /** 全部可用后端类型。 */
    public static final Set<String> SUPPORTED_PROVIDERS = Set.of("inmemory", "jvector", "pgvector");

    private VectorProviderResolver() {}

    /**
     * 从环境解析最终生效类型（供自动配置条件判断，此时 properties Bean 尚未绑定）。
     *
     * @param environment Spring 环境。
     * @return 小写类型标识；未配置时为 {@code inmemory}。
     */
    public static String resolveType(Environment environment) {
        String infrastructure = environment.getProperty("shiyu.infrastructure.vector.provider");
        if (infrastructure != null && !infrastructure.isBlank()) {
            return infrastructure.trim().toLowerCase(Locale.ROOT);
        }
        String legacy = environment.getProperty("shiyu.vector-store.type", "inmemory");
        return legacy.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 按两个配置源解析并校验最终类型，冲突时记 WARN。
     *
     * @param properties legacy 配置，提供兜底类型。
     * @param infrastructureProperties 新版配置，{@code provider} 非空时胜出。
     * @return 小写类型标识。
     * @throws IllegalArgumentException 类型不在可用集合内。
     */
    public static String resolve(
            VectorStoreProperties properties,
            VectorInfrastructureProperties infrastructureProperties) {
        String legacyType = properties.getType();
        String infrastructureProvider = infrastructureProperties.getProvider();
        String resolvedType = infrastructureProperties.resolveProvider(legacyType);
        String source;
        if (infrastructureProvider != null && !infrastructureProvider.isBlank()) {
            source = "shiyu.infrastructure.vector.provider";
            if (legacyType != null && !resolvedType.equalsIgnoreCase(legacyType)) {
                log.warn(
                        "shiyu.infrastructure.vector.provider={} 覆盖 shiyu.vector-store.type={}，实际生效的向量 provider={}",
                        infrastructureProvider.trim(),
                        legacyType,
                        resolvedType);
            } else {
                log.info(
                        "向量 provider 由 shiyu.infrastructure.vector.provider 指定：{}",
                        resolvedType);
            }
        } else {
            source = "shiyu.vector-store.type";
            log.info("向量 provider 由 shiyu.vector-store.type 指定：{}", resolvedType);
        }
        validateProvider(resolvedType, source);
        return resolvedType.toLowerCase(Locale.ROOT);
    }

    /**
     * 校验 provider 取值合法。
     *
     * @param provider 待校验类型。
     * @param source 配置源名称，用于错误定位。
     * @throws IllegalArgumentException 类型为空或不在可用集合内。
     */
    public static void validateProvider(String provider, String source) {
        if (provider == null
                || !SUPPORTED_PROVIDERS.contains(provider.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException(
                    "不支持的向量 provider: "
                            + provider
                            + "（来自 "
                            + source
                            + "），可用类型: "
                            + SUPPORTED_PROVIDERS);
        }
    }

    /**
     * 打开默认命名空间 {@code global/default} 的存储（各实现模块的默认 Bean 共用）。
     *
     * @param provider 已解析类型的 provider。
     * @param properties 提供默认维度与数据目录。
     * @return 默认命名空间的向量存储。
     */
    public static VectorStore openDefault(
            VectorStoreProvider provider, VectorStoreProperties properties) {
        log.info(
                "创建默认 VectorStore: type={}, dataDirPresent={}",
                provider.type(),
                properties.getResolvedDataDir() != null);
        return provider.open(
                VectorStoreOptions.of(
                        "global/default",
                        properties.getDimension(),
                        properties.getResolvedDataDir()));
    }
}
