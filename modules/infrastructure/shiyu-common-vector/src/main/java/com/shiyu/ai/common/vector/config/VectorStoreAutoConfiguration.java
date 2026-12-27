package com.shiyu.ai.common.vector.config;

import com.shiyu.ai.common.vector.api.VectorStoreProvider;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * 向量契约装配：绑定配置属性，并在没有任何实现模块提供
 * {@link VectorStoreProvider} 时给出明确的启动失败原因。
 *
 * <p>实现由引入的模块决定（类比事件模块）：{@code shiyu-common-vector-jvector}
 * 提供 inmemory/jvector（默认），{@code shiyu-common-vector-pgvector} 提供 pgvector
 * 且装配优先。配置的 type 与已引入实现不匹配时，本兜底 Bean 抛错指明该引入哪个模块，
 * 而不是以缺 Bean 的晦涩错误失败。
 */
@AutoConfiguration(
        afterName = {
            "com.shiyu.ai.common.vector.config.JVectorStoreAutoConfiguration",
            "com.shiyu.ai.common.vector.config.PgVectorStoreAutoConfiguration"
        })
@EnableConfigurationProperties({VectorStoreProperties.class, VectorInfrastructureProperties.class})
public class VectorStoreAutoConfiguration {

    /**
     * 兜底 provider：仅当实现模块与用户 Bean 都未提供时注册，创建即失败并指明修复方式。
     *
     * @param environment 用于解析配置的最终类型。
     * @return 永不返回，恒抛 {@link IllegalStateException}。
     */
    @Bean
    @ConditionalOnMissingBean(VectorStoreProvider.class)
    public VectorStoreProvider missingVectorStoreProvider(Environment environment) {
        String type = VectorProviderResolver.resolveType(environment);
        VectorProviderResolver.validateProvider(
                type,
                environment.getProperty("shiyu.infrastructure.vector.provider") != null
                        ? "shiyu.infrastructure.vector.provider"
                        : "shiyu.vector-store.type");
        String module =
                "pgvector".equals(type)
                        ? "shiyu-common-vector-pgvector"
                        : "shiyu-common-vector-jvector";
        throw new IllegalStateException(
                "向量 provider type="
                        + type
                        + " 没有可用实现：请在组装层引入 "
                        + module
                        + "，或把 shiyu.vector-store.type 改为已引入实现支持的类型");
    }
}
