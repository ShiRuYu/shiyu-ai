package com.shiyu.ai.common.vector.factory;

import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.config.VectorStoreProperties;
import com.shiyu.ai.common.vector.implementation.InMemoryVectorStore;
import com.shiyu.ai.common.vector.implementation.JVectorStore;
import com.shiyu.ai.kernel.context.TenantScope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 创建或提供 向量 Store 相关的业务组件和运行时能力。
 */
@Slf4j
public class VectorStoreFactory {

    /**
     * 创建或保存 向量 Store 相关业务数据，并返回处理结果。
     *
     * @param type 用于完成本次业务处理的 type 参数。
     * @param properties 用于完成本次业务处理的 properties 参数。
     * @return 返回 向量 Store 相关操作生成的结果数据。
     */
    public static VectorStore create(String type, VectorStoreProperties properties) {
        return create(type, properties, null);
    }

    /**
     * 创建或保存 向量 Store 相关业务数据，并返回处理结果。
     *
     * @param type 用于完成本次业务处理的 type 参数。
     * @param properties 用于完成本次业务处理的 properties 参数。
     * @param jdbcTemplate 用于完成本次业务处理的 jdbcTemplate 参数。
     * @return 返回 向量 Store 相关操作生成的结果数据。
     */
    public static VectorStore create(
            String type, VectorStoreProperties properties, JdbcTemplate jdbcTemplate) {
        VectorStore store =
                switch (type.toLowerCase()) {
                    case "inmemory" -> new InMemoryVectorStore(properties.getDimension());
                    case "jvector" -> new JVectorStore(properties);
                    case "pgvector" -> {
                        if (jdbcTemplate == null) {
                            throw new IllegalStateException(
                                    "pgvector requires JdbcTemplate and a PostgreSQL DataSource");
                        }
                        yield new com.shiyu.ai.common.vector.implementation.PgVectorStore(
                                jdbcTemplate, resolveTenantNamespace(), properties.getDimension());
                    }
                    default ->
                            throw new IllegalArgumentException(
                                    "未知的 VectorStore 类型: "
                                            + type
                                            + "，可用类型: inmemory, jvector, pgvector");
                };
        log.info(
                "VectorStore 已创建: type={}, class={}",
                store.type(),
                store.getClass().getSimpleName());
        return store;
    }

    /**
     * 工厂创建的 pgvector 存储按当前租户确定命名空间。
     *
     * <p>调用线程未绑定租户时明确失败，绝不静默回落到全局命名空间，避免不同租户的数据
     * 写进同一个向量空间。命名空间格式与上层业务一致（{@code tenant/<tenantId>}）。
     */
    private static String resolveTenantNamespace() {
        return "tenant/" + TenantScope.require().value();
    }
}
