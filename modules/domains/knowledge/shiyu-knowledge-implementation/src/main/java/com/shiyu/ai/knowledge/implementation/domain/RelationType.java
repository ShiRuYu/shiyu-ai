package com.shiyu.ai.knowledge.implementation.domain;

import lombok.Getter;

import java.util.Locale;

/**
 * 知识点图边关系类型，持久化与 API 均使用枚举名作为编码。
 */
@Getter
public enum RelationType {
    PRE("前置知识"),
    NEXT("后续知识"),
    INCLUDE("包含关系"),
    RELATED("相关知识点"),
    SIMILAR("相似知识点"),
    BELONG("属于");

    /**
     * label 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final String label;

    RelationType(String label) {
        this.label = label;
    }

    /**
     * 返回持久化与 API 使用的关系类型编码。
     *
     * @return 枚举名编码
     */
    public String code() {
        return name();
    }

    /**
     * 按编码解析图边关系类型，忽略大小写与首尾空白。
     *
     * @param code 持久化或 API 传入的关系类型编码
     * @return 对应枚举；编码为空或未知时返回 null，由调用方告警并跳过分类
     */
    public static RelationType fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        for (RelationType type : values()) {
            if (type.name().equals(normalized)) {
                return type;
            }
        }
        return null;
    }
}
