package com.shiyu.ai.common.vector.api;

import com.shiyu.ai.common.vector.model.VectorStoreOptions;

/**
 * 按命名空间打开向量存储的工厂接口：同一 provider 固定一种后端类型（inmemory/jvector/pgvector），
 * 调用方以 {@link VectorStoreOptions} 指定命名空间、维度与数据目录，隔离不同租户/知识库的向量空间。
 */
public interface VectorStoreProvider extends AutoCloseable {

    /**
     * 返回本 provider 打开的存储类型。
     *
     * @return 后端类型标识，小写，如 {@code inmemory}、{@code jvector}、{@code pgvector}。
     */
    String type();

    /**
     * 打开（必要时创建）指定命名空间的向量存储。
     *
     * @param options 命名空间、向量维度与数据目录（目录可空，由实现按命名空间推导）。
     * @return 可直接读写的存储实例；同命名空间重复打开是否复用同一实例由实现决定。
     */
    VectorStore open(VectorStoreOptions options);

    /**
     * 删除指定命名空间的全部向量数据并释放其实例；默认无操作，不支持删除的 provider 保持默认。
     *
     * @param options 要删除的命名空间及其维度/目录。
     */
    default void drop(VectorStoreOptions options) {}

    /**
     * 关闭 provider 及其缓存的全部存储实例；默认无操作。
     */
    @Override
    default void close() {}
}
