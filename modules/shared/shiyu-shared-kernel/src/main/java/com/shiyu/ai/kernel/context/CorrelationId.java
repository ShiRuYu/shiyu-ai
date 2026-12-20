package com.shiyu.ai.kernel.context;

import java.util.Objects;
import java.util.UUID;

/**
 * 请求/事件关联 ID 值对象：非空非空白字符串，贯穿日志与事件信封以串联一次调用链。
 */
public record CorrelationId(String value) {

    public CorrelationId {
        Objects.requireNonNull(value, "correlationId must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException("correlationId must not be blank");
        }
    }

    /**
     * 生成随机 UUID 关联 ID，用于新请求或新事件没有上游关联 ID 时。
     *
     * @return 新生成的关联 ID
     */
    public static CorrelationId random() {
        return new CorrelationId(UUID.randomUUID().toString());
    }
}
