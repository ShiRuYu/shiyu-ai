package com.shiyu.ai.common.vector.model;

/**
 * 打开某个命名空间向量存储所需的参数：命名空间决定数据隔离边界，维度决定向量长度校验，
 * 数据目录仅本地文件型后端（jvector）使用。构造时校验命名空间非空、维度大于 0。
 */
public record VectorStoreOptions(String namespace, int dimension, String dataDir) {

    public VectorStoreOptions {
        if (namespace == null || namespace.isBlank()) {
            throw new IllegalArgumentException("Vector store namespace must not be blank");
        }
        if (dimension <= 0) {
            throw new IllegalArgumentException("Vector dimension must be greater than zero");
        }
    }

    /**
     * 构造一组打开参数，校验同规范构造器。
     *
     * @param namespace 命名空间，如 {@code tenant/<id>} 或 {@code global/default}，不可为空。
     * @param dimension 向量维度，必须大于 0。
     * @param dataDir 本地数据目录，可为 null（由 provider 按命名空间推导）。
     * @return 参数对象。
     */
    public static VectorStoreOptions of(String namespace, int dimension, String dataDir) {
        return new VectorStoreOptions(namespace, dimension, dataDir);
    }
}
