package com.shiyu.ai.common.vector.factory;

import com.shiyu.ai.common.vector.api.VectorStore;
import com.shiyu.ai.common.vector.api.VectorStoreProvider;
import com.shiyu.ai.common.vector.config.VectorStoreProperties;
import com.shiyu.ai.common.vector.model.VectorStoreOptions;

import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 按装配时解析出的固定类型打开各命名空间存储的 provider。
 *
 * <p>inmemory 按命名空间缓存并复用同一实例（维度不一致时报错）；jvector/pgvector 每次打开都新建实例，
 * 前者数据目录取 options 指定值、缺省时在默认目录下按清洗后的命名空间分子目录，
 * 后者以命名空间隔离表内数据。
 */
public final class ConfiguredVectorStoreProvider implements VectorStoreProvider {

    /** 维度与数据目录等默认值来源（类型以 {@link #resolvedType} 为准）。 */
    private final VectorStoreProperties defaults;
    /** pgvector 后端使用的 JdbcTemplate；其他类型可为 null。 */
    private final JdbcTemplate jdbcTemplate;
    /**
     * 装配时解析出的最终生效类型（见 {@code VectorStoreAutoConfiguration}：infrastructure 的
     * provider 优先于 legacy 的 {@code VectorStoreProperties.type}）。显式持有解析结果，不再反向
     * 改写共享的 {@code defaults} Bean，避免“配置值被装配过程悄悄改掉”。
     */
    private final String resolvedType;
    private final Map<String, InMemoryHandle> inMemoryStores = new ConcurrentHashMap<>();

    /**
     * 以 {@code defaults.getType()} 为类型构造 provider（无 JdbcTemplate，pgvector 不可用）。
     *
     * @param defaults 类型、维度与数据目录的默认值。
     */
    public ConfiguredVectorStoreProvider(VectorStoreProperties defaults) {
        this(defaults, null);
    }

    /**
     * 以 {@code defaults.getType()} 为类型构造 provider。
     *
     * @param defaults 类型、维度与数据目录的默认值。
     * @param jdbcTemplate pgvector 后端使用的 JdbcTemplate，其他类型可传 null。
     */
    public ConfiguredVectorStoreProvider(
            VectorStoreProperties defaults, JdbcTemplate jdbcTemplate) {
        this(defaults, jdbcTemplate, defaults == null ? null : defaults.getType());
    }

    /**
     * 用装配时已解析出的最终类型构造 provider。
     *
     * <p>调用方（{@code VectorStoreAutoConfiguration}）已经按“infrastructure 优先于 legacy”的规则
     * 解析出类型，这里直接持有解析结果；不要再用 {@code defaults.getType()} 兜底，以免两个配置源的
     * 优先级在 provider 内部又被绕过。
     *
     * @param defaults 维度与数据目录等默认值（类型以 {@code type} 为准，不再读 {@code defaults.getType()}）。
     * @param jdbcTemplate pgvector 后端使用的 JdbcTemplate，其他类型可传 null。
     * @param type 装配时解析出的最终生效类型。
     */
    public ConfiguredVectorStoreProvider(
            VectorStoreProperties defaults, JdbcTemplate jdbcTemplate, String type) {
        this.defaults = defaults;
        this.jdbcTemplate = jdbcTemplate;
        this.resolvedType = Objects.requireNonNull(type, "type is required");
    }

    /**
     * 返回装配时解析出的最终后端类型。
     *
     * @return 小写类型标识：inmemory、jvector 或 pgvector。
     */
    @Override
    public String type() {
        return resolvedType.toLowerCase(Locale.ROOT);
    }

    /**
     * 打开指定命名空间的存储：inmemory 复用缓存实例且校验维度一致，jvector/pgvector 每次新建。
     *
     * @param options 命名空间、维度与数据目录（目录为空时按命名空间推导子目录）。
     * @return 该命名空间的向量存储。
     */
    @Override
    public VectorStore open(VectorStoreOptions options) {
        if ("inmemory".equals(type())) {
            InMemoryHandle handle =
                    inMemoryStores.compute(
                            options.namespace(),
                            (namespace, existing) -> {
                                if (existing != null
                                        && existing.dimension() != options.dimension()) {
                                    throw new IllegalArgumentException(
                                            "Vector dimension mismatch for namespace "
                                                    + namespace
                                                    + ": expected "
                                                    + existing.dimension()
                                                    + ", actual "
                                                    + options.dimension());
                                }
                                return existing != null
                                        ? existing
                                        : new InMemoryHandle(options.dimension(), create(options));
                            });
            return handle.store();
        }
        return create(options);
    }

    /**
     * 删除指定命名空间的全部向量：pgvector 清空表内该命名空间数据；
     * inmemory 移除缓存实例并清空关闭；jvector 删除该命名空间目录下的
     * {@code hnsw.index} 与 {@code metadata.dat} 两个数据文件（不递归删目录，
     * 不触碰其他命名空间）。jvector 实例不由本 provider 缓存，调用方须先关闭
     * 该命名空间的已打开实例，否则其后续 flush 会把数据写回。
     *
     * @param options 要删除的命名空间及其维度。
     */
    @Override
    public void drop(VectorStoreOptions options) {
        if ("pgvector".equals(type())) {
            new com.shiyu.ai.common.vector.implementation.PgVectorStore(
                            jdbcTemplate, options.namespace(), options.dimension())
                    .rebuild();
            return;
        }
        if ("jvector".equals(type())) {
            Path dir = Path.of(resolveDataDir(options));
            try {
                Files.deleteIfExists(dir.resolve("hnsw.index"));
                Files.deleteIfExists(dir.resolve("metadata.dat"));
            } catch (IOException e) {
                throw new UncheckedIOException(
                        "failed to drop jvector namespace " + options.namespace(), e);
            }
            return;
        }
        InMemoryHandle handle = inMemoryStores.remove(options.namespace());
        if (handle != null) {
            handle.store().rebuild();
            handle.store().close();
        }
    }

    /**
     * 关闭并清空缓存的全部 inmemory 实例；jvector/pgvector 实例不在此管理。
     */
    @Override
    public void close() {
        inMemoryStores.values().forEach(handle -> handle.store().close());
        inMemoryStores.clear();
    }

    private VectorStore create(VectorStoreOptions options) {
        VectorStoreProperties properties = new VectorStoreProperties();
        properties.setType(type());
        properties.setDimension(options.dimension());
        properties.setDataDir(resolveDataDir(options));
        if ("pgvector".equals(type())) {
            return new com.shiyu.ai.common.vector.implementation.PgVectorStore(
                    jdbcTemplate, options.namespace(), options.dimension());
        }
        return VectorStoreFactory.create(type(), properties, jdbcTemplate);
    }

    private String resolveDataDir(VectorStoreOptions options) {
        if (options.dataDir() != null && !options.dataDir().isBlank()) {
            return options.dataDir();
        }
        String safeNamespace = options.namespace().replaceAll("[^a-zA-Z0-9._-]+", "_");
        return Path.of(defaults.getResolvedDataDir(), safeNamespace).toString();
    }

    /**
     * 缓存的 inmemory 实例及其维度，用于复用时校验维度一致。
     */
    private record InMemoryHandle(int dimension, VectorStore store) {}
}
