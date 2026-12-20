package com.shiyu.ai.common.vector.config;

import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.api.VectorStoreProvider;
import com.shiyu.ai.common.vector.factory.ConfiguredVectorStoreProvider;
import com.shiyu.ai.common.vector.model.VectorStoreOptions;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.SQLException;
import java.util.Locale;
import java.util.Set;

/**
 * 向量存储的 Spring 装配：解析最终 provider（infrastructure 配置优先于 legacy 类型，冲突时记 WARN），
 * 启动期即校验类型合法、pgvector 必须连 PostgreSQL，再注册 {@link VectorStoreProvider}
 * 与默认命名空间 {@code global/default} 的 {@link VectorStore} 两个 Bean（均可被用户 Bean 覆盖）。
 */
@Slf4j
@Configuration
@EnableConfigurationProperties({VectorStoreProperties.class, VectorInfrastructureProperties.class})
public class VectorStoreAutoConfiguration {

    private static final Set<String> SUPPORTED_PROVIDERS = Set.of("inmemory", "jvector", "pgvector");

    /**
     * 注册 {@link VectorStoreProvider} Bean：解析并校验最终 provider 后构造
     * {@link ConfiguredVectorStoreProvider}。
     *
     * <p>两个配置源的优先级是明确的：{@code shiyu.infrastructure.vector.provider} 非空时胜出，否则沿用
     * legacy 的 {@code shiyu.vector-store.type}。两者都配了不同值时记一条 WARN（不再静默覆盖），解析出
     * 的类型立即校验（非法值启动即失败），且不再反向改写共享的 {@code VectorStoreProperties} Bean。
     *
     * @param properties legacy 配置，提供兜底类型及维度/数据目录默认值。
     * @param infrastructureProperties 新版配置，{@code provider} 非空时胜出。
     * @param jdbcTemplates pgvector 时必需的 JdbcTemplate 来源；其他类型可缺失。
     * @return 已绑定最终类型与可选 JdbcTemplate 的 provider。
     */
    @Bean
    @ConditionalOnMissingBean(VectorStoreProvider.class)
    public VectorStoreProvider vectorStoreProvider(
            VectorStoreProperties properties,
            VectorInfrastructureProperties infrastructureProperties,
            ObjectProvider<JdbcTemplate> jdbcTemplates) {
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
        JdbcTemplate jdbc = jdbcTemplates.getIfAvailable();
        validateProviderDataSource(resolvedType, jdbc);
        log.info("创建 VectorStoreProvider: type={}", resolvedType);
        return new ConfiguredVectorStoreProvider(properties, jdbc, resolvedType);
    }

    /**
     * 注册默认 {@link VectorStore} Bean：以命名空间 {@code global/default}、配置的维度与数据目录
     * 打开存储，容器关闭时调用其 {@code close()}。
     *
     * @param provider 已解析类型的 provider。
     * @param properties 提供默认维度与数据目录。
     * @return 默认命名空间的向量存储。
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(VectorStore.class)
    public VectorStore vectorStore(VectorStoreProvider provider, VectorStoreProperties properties) {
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

    /**
     * 校验解析出的向量 provider 取值。非法值在装配时立即失败，并指明是哪个配置源给的值、可用值有哪些，
     * 而不是等到第一次打开存储时才在工厂里报错。
     */
    static void validateProvider(String provider, String source) {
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

    private void validateProviderDataSource(String provider, JdbcTemplate jdbc) {
        if (!"pgvector".equalsIgnoreCase(provider)) {
            return;
        }
        if (jdbc == null || jdbc.getDataSource() == null) {
            throw new IllegalStateException("pgvector requires a PostgreSQL DataSource");
        }
        try (var connection = jdbc.getDataSource().getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            if (product == null
                    || !product.toLowerCase(java.util.Locale.ROOT).contains("postgresql")) {
                throw new IllegalStateException(
                        "pgvector requires PostgreSQL; actual database=" + product);
            }
        } catch (SQLException exception) {
            throw new IllegalStateException(
                    "Unable to validate pgvector PostgreSQL connection", exception);
        }
    }
}
