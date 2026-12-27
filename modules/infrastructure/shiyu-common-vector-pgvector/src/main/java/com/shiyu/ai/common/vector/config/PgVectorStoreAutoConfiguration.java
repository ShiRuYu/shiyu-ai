package com.shiyu.ai.common.vector.config;

import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.api.VectorStoreProvider;
import com.shiyu.ai.common.vector.factory.PgVectorStoreProvider;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.SQLException;
import java.util.Locale;

/**
 * pgvector 实现装配（引入 shiyu-common-vector-pgvector 且配置 type=pgvector 时生效）：
 * 以 {@code beforeName} 排在 jvector 实现之前，jvector 的 provider 因
 * {@link ConditionalOnMissingBean} 退让——两个实现都引入时 pgvector 优先（类比 event-kafka）。
 * 启动期即校验数据源确为 PostgreSQL。
 */
@Slf4j
@AutoConfiguration(
        beforeName = "com.shiyu.ai.common.vector.config.JVectorStoreAutoConfiguration")
@Conditional(PgVectorStoreAutoConfiguration.PgVectorTypeCondition.class)
@EnableConfigurationProperties({VectorStoreProperties.class, VectorInfrastructureProperties.class})
public class PgVectorStoreAutoConfiguration {

    /** 配置 type 为 pgvector 时匹配。 */
    static class PgVectorTypeCondition implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            return VectorProviderResolver.resolveType(context.getEnvironment()).equals("pgvector");
        }
    }

    /**
     * 注册 pgvector {@link VectorStoreProvider} Bean，校验数据源为 PostgreSQL。
     *
     * @param properties legacy 配置。
     * @param infrastructureProperties 新版配置，{@code provider} 非空时胜出。
     * @param jdbcTemplates 必需的 JdbcTemplate 来源。
     * @return pgvector provider。
     */
    @Bean
    @ConditionalOnMissingBean(VectorStoreProvider.class)
    public VectorStoreProvider vectorStoreProvider(
            VectorStoreProperties properties,
            VectorInfrastructureProperties infrastructureProperties,
            ObjectProvider<JdbcTemplate> jdbcTemplates) {
        VectorProviderResolver.resolve(properties, infrastructureProperties);
        JdbcTemplate jdbc = jdbcTemplates.getIfAvailable();
        validatePostgreSql(jdbc);
        log.info("创建 VectorStoreProvider: type=pgvector");
        return new PgVectorStoreProvider(jdbc);
    }

    /**
     * 注册默认 {@link VectorStore} Bean，容器关闭时调用其 {@code close()}。
     *
     * @param provider pgvector provider。
     * @param properties 提供默认维度。
     * @return 默认命名空间的向量存储。
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(VectorStore.class)
    public VectorStore vectorStore(VectorStoreProvider provider, VectorStoreProperties properties) {
        return VectorProviderResolver.openDefault(provider, properties);
    }

    private void validatePostgreSql(JdbcTemplate jdbc) {
        if (jdbc == null || jdbc.getDataSource() == null) {
            throw new IllegalStateException("pgvector requires a PostgreSQL DataSource");
        }
        try (var connection = jdbc.getDataSource().getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase(Locale.ROOT).contains("postgresql")) {
                throw new IllegalStateException(
                        "pgvector requires PostgreSQL; actual database=" + product);
            }
        } catch (SQLException exception) {
            throw new IllegalStateException(
                    "Unable to validate pgvector PostgreSQL connection", exception);
        }
    }
}
