package com.shiyu.ai.memory.implementation.domain.magma.port;

import com.shiyu.ai.common.foundation.exception.BaseBizException;

/**
 * 标识语义记忆操作无法安全使用配置的向量索引。
 *
 * <p>类型保留：检索侧单独捕获它并原样上抛（不降级为关键词召回），与普通
 * 运行时故障的降级口径不同。整型码取 409 保持逃逸映射不变：收敛前它继承
 * IllegalStateException，未被捕获时全局处理器映射 409。
 */
public class MemorySemanticIndexUnavailableException extends BaseBizException {
    private static final long serialVersionUID = 1L;

    public MemorySemanticIndexUnavailableException(String message) {
        super(message, 409);
    }
}
