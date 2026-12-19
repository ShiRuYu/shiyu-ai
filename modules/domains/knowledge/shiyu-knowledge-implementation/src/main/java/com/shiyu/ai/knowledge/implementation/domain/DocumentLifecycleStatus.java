package com.shiyu.ai.knowledge.implementation.domain;

import lombok.Getter;

import java.util.Locale;

/**
 * 知识文档生命周期状态，持久化与 API 均使用枚举名作为编码。
 */
@Getter
public enum DocumentLifecycleStatus {
    DRAFT("草稿"),
    REVIEWING("审核中"),
    PUBLISHED("已发布"),
    ARCHIVED("已归档");

    /**
     * label 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final String label;

    DocumentLifecycleStatus(String label) {
        this.label = label;
    }

    /**
     * 返回持久化与 API 使用的生命周期状态编码。
     *
     * @return 枚举名编码
     */
    public String code() {
        return name();
    }

    /**
     * 按编码解析生命周期状态，忽略大小写与首尾空白。
     *
     * @param code API 传入的生命周期状态编码
     * @return 对应枚举；编码为空时返回 null（表示不按状态过滤），未知编码抛
     *         {@link IllegalArgumentException}
     */
    public static DocumentLifecycleStatus fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        for (DocumentLifecycleStatus status : values()) {
            if (status.name().equals(normalized)) {
                return status;
            }
        }
        throw new IllegalArgumentException("未知文档生命周期状态: " + code);
    }
}
