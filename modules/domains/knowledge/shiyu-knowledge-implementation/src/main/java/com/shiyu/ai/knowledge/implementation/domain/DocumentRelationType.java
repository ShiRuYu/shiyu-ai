package com.shiyu.ai.knowledge.implementation.domain;

import java.util.Locale;

/**
 * 文档与文档之间的关系类型，持久化与 API 均使用枚举名作为编码。
 */
public enum DocumentRelationType {
    REFERENCES,
    SUPERSEDES,
    DERIVED_FROM,
    TRANSLATION_OF,
    DUPLICATE_OF,
    RELATED_TO;

    /**
     * 返回持久化与 API 使用的关系类型编码。
     *
     * @return 枚举名编码
     */
    public String code() {
        return name();
    }

    /**
     * 按编码解析文档关系类型，忽略大小写与首尾空白。
     *
     * @param code 持久化或 API 传入的关系类型编码
     * @return 对应枚举；编码为空或未知时返回 null，由调用方决定默认或报错
     */
    public static DocumentRelationType fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        for (DocumentRelationType type : values()) {
            if (type.name().equals(normalized)) {
                return type;
            }
        }
        return null;
    }
}
