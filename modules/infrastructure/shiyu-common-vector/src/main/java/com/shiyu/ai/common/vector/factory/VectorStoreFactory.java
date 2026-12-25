package com.shiyu.ai.common.vector.factory;

import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.config.VectorStoreProperties;
import com.shiyu.ai.common.vector.implementation.InMemoryVectorStore;
import com.shiyu.ai.common.vector.implementation.JVectorStore;
import com.shiyu.ai.common.vector.implementation.PgVectorStore;
import com.shiyu.ai.kernel.context.TenantScope;

import lombok.extern.slf4j.Slf4j;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 按类型字符串直接创建单个 {@link VectorStore} 的静态工厂，不做命名空间缓存；
 * 需要按命名空间打开/复用时走 {@link ConfiguredVectorStoreProvider}。
 */
@Slf4j
public class VectorStoreFactory {

    /**
     * 创建向量存储（无 JdbcTemplate，pgvector 不可用）。
     *
     * @param type 后端类型：inmemory、jvector 或 pgvector（大小写不敏感）。
     * @param properties 维度与数据目录。
     * @return 新建的存储实例；类型未知时抛 {@link IllegalArgumentException}。
     */
    public static VectorStore create(String type, VectorStoreProperties properties) {
        return create(type, properties, null);
    }

    /**
     * 按类型创建向量存储：inmemory 只用维度，jvector 用维度与数据目录，
     * pgvector 要求 JdbcTemplate 非空且命名空间取当前租户 {@code tenant/<tenantId>}（未绑定租户时失败），
     * 创建时即初始化表结构。
     *
     * @param type 后端类型：inmemory、jvector 或 pgvector（大小写不敏感）。
     * @param properties 维度与数据目录。
     * @param jdbcTemplate pgvector 必需，其他类型可传 null。
     * @return 新建的存储实例；类型未知时抛 {@link IllegalArgumentException}。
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
                        PgVectorStore pgStore =
                                new PgVectorStore(
                                        jdbcTemplate,
                                        resolveTenantNamespace(),
                                        properties.getDimension());
                        // 构造只校验；工厂创建即显式初始化，保持原构造期 fail-fast 语义
                        // （DDL 同一 DataSource + 维度只跑一次，见 PgVectorStore.init）。
                        pgStore.init();
                        yield pgStore;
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
