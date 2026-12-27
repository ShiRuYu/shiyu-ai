package com.shiyu.ai.common.vector.factory;

import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.api.VectorStoreProvider;
import com.shiyu.ai.common.vector.implementation.PgVectorStore;
import com.shiyu.ai.common.vector.model.VectorStoreOptions;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Objects;

/**
 * pgvector 实现模块的 provider：以命名空间隔离表内数据打开存储，
 * 打开时显式初始化表结构（构造本身不跑 DDL，扩展缺失/维度冲突在打开时失败）。
 */
public final class PgVectorStoreProvider implements VectorStoreProvider {

    private final JdbcTemplate jdbcTemplate;

    /**
     * @param jdbcTemplate pgvector 后端使用的 JdbcTemplate，必须连 PostgreSQL。
     */
    public PgVectorStoreProvider(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate is required");
    }

    @Override
    public String type() {
        return "pgvector";
    }

    /**
     * 打开指定命名空间的存储并初始化表结构。
     *
     * @param options 命名空间与维度（数据目录不使用）。
     * @return 该命名空间的向量存储。
     */
    @Override
    public VectorStore open(VectorStoreOptions options) {
        VectorNamespaces.validate(options.namespace());
        PgVectorStore store =
                new PgVectorStore(jdbcTemplate, options.namespace(), options.dimension());
        store.init();
        return store;
    }

    /**
     * 删除指定命名空间的全部向量：只删行、不先建表/建索引，表不存在视为已删除。
     *
     * @param options 要删除的命名空间及其维度。
     */
    @Override
    public void drop(VectorStoreOptions options) {
        VectorNamespaces.validate(options.namespace());
        new PgVectorStore(jdbcTemplate, options.namespace(), options.dimension()).rebuild();
    }
}
