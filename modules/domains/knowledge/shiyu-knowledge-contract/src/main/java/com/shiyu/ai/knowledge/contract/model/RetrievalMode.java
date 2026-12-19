package com.shiyu.ai.knowledge.contract.model;

import java.util.Locale;

/**
 * 定义 Retrieval Mode 可用的枚举值及其业务语义。
 */
public enum RetrievalMode {
    KEYWORD,
    VECTOR,
    HYBRID;

    /**
     * 按编码解析检索模式，忽略大小写与首尾空白；Web 入参历史别名
     * {@code SEMANTIC} 归一为 {@link #VECTOR}。
     *
     * @param code API 传入的检索模式编码
     * @return 对应枚举；编码为空或未知时返回 null，由调用方决定默认或报错
     */
    public static RetrievalMode fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        if ("SEMANTIC".equals(normalized)) {
            return VECTOR;
        }
        for (RetrievalMode mode : values()) {
            if (mode.name().equals(normalized)) {
                return mode;
            }
        }
        return null;
    }
}
