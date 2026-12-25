package com.shiyu.ai.common.vector.api;

import com.shiyu.ai.common.foundation.exception.BaseBizException;

import java.io.Serial;

/**
 * 向量存储故障：检索、索引构建或落盘失败时抛出，与「无命中/空库」严格区分，
 * 调用方据此决定降级（如 HYBRID 回退全文）还是上抛，而不是把故障当空结果。
 *
 * <p>整型码取 409 保持逃逸映射不变：收敛前它继承 IllegalStateException，
 * 未被捕获时全局处理器映射 409 并回显消息。原先按 IllegalStateException
 * 捕获降级的调用方（如 HYBRID 检索降级）须改为同时捕获本类型。
 */
public class VectorStoreException extends BaseBizException {

    /** 序列化版本号。 */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 以故障说明与根因构造。
     *
     * @param message 故障说明，含命名空间等定位信息
     * @param cause 底层根因
     */
    public VectorStoreException(String message, Throwable cause) {
        super(message, 409, cause);
    }
}
