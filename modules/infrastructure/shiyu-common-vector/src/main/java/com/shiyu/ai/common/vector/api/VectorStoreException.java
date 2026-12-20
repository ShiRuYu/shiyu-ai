package com.shiyu.ai.common.vector.api;

import java.io.Serial;

/**
 * 向量存储故障：检索、索引构建或落盘失败时抛出，与「无命中/空库」严格区分，
 * 调用方据此决定降级（如 HYBRID 回退全文）还是上抛，而不是把故障当空结果。
 *
 * <p>继承 {@link IllegalStateException}，与 pgvector 实现既有的失败口径一致，
 * 已按 IllegalStateException 捕获降级的调用方无需改动。
 */
public class VectorStoreException extends IllegalStateException {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 以故障说明与根因构造。
     *
     * @param message 故障说明，含命名空间等定位信息
     * @param cause 底层根因
     */
    public VectorStoreException(String message, Throwable cause) {
        super(message, cause);
    }
}
