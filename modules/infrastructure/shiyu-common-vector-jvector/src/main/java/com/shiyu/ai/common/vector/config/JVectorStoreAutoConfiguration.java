package com.shiyu.ai.common.vector.config;

import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.api.VectorStoreProvider;
import com.shiyu.ai.common.vector.factory.ConfiguredVectorStoreProvider;

import lombok.extern.slf4j.Slf4j;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * jvector 实现装配（引入 shiyu-common-vector-jvector 即生效，默认实现）：
 * 配置 type 为 inmemory/jvector 时注册 {@link VectorStoreProvider} 与默认命名空间
 * {@code global/default} 的 {@link VectorStore}（均可被用户 Bean 覆盖）。
 *
 * <p>type=pgvector 时本装配整体退让，由 pgvector 实现模块接管；未引入 pgvector
 * 模块时契约模块的兜底装配会给出明确报错。
 */
@Slf4j
@AutoConfiguration
@Conditional(JVectorStoreAutoConfiguration.JVectorTypeCondition.class)
@EnableConfigurationProperties({VectorStoreProperties.class, VectorInfrastructureProperties.class})
public class JVectorStoreAutoConfiguration {

    /** 配置 type 为 inmemory/jvector 时匹配。 */
    static class JVectorTypeCondition implements Condition {
        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            String type = VectorProviderResolver.resolveType(context.getEnvironment());
            return type.equals("inmemory") || type.equals("jvector");
        }
    }

    /**
     * 注册 {@link VectorStoreProvider} Bean：解析并校验最终 provider 后构造
     * {@link ConfiguredVectorStoreProvider}。
     *
     * @param properties legacy 配置，提供兜底类型及维度/数据目录默认值。
     * @param infrastructureProperties 新版配置，{@code provider} 非空时胜出。
     * @return 已绑定最终类型的 provider。
     */
    @Bean
    @ConditionalOnMissingBean(VectorStoreProvider.class)
    public VectorStoreProvider vectorStoreProvider(
            VectorStoreProperties properties,
            VectorInfrastructureProperties infrastructureProperties) {
        String resolvedType = VectorProviderResolver.resolve(properties, infrastructureProperties);
        log.info("创建 VectorStoreProvider: type={}", resolvedType);
        return new ConfiguredVectorStoreProvider(properties, resolvedType);
    }

    /**
     * 注册默认 {@link VectorStore} Bean，容器关闭时调用其 {@code close()}。
     *
     * @param provider 已解析类型的 provider。
     * @param properties 提供默认维度与数据目录。
     * @return 默认命名空间的向量存储。
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(VectorStore.class)
    public VectorStore vectorStore(VectorStoreProvider provider, VectorStoreProperties properties) {
        return VectorProviderResolver.openDefault(provider, properties);
    }
}
