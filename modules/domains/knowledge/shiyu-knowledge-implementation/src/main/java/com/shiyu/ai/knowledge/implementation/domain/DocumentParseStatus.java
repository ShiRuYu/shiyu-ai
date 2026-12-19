package com.shiyu.ai.knowledge.implementation.domain;

import lombok.Getter;

import java.util.Locale;

/**
 * 知识文档解析状态，持久化与 API 均使用枚举名作为编码。
 */
@Getter
public enum DocumentParseStatus {
    PENDING("待解析"),
    READY("解析完成"),
    FAILED("解析失败");

    /**
     * label 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final String label;

    DocumentParseStatus(String label) {
        this.label = label;
    }

    /**
     * 返回持久化与 API 使用的解析状态编码。
     *
     * @return 枚举名编码
     */
    public String code() {
        return name();
    }

    /**
     * 按编码解析文档解析状态，忽略大小写与首尾空白。
     *
     * @param code API 传入的解析状态编码
     * @return 对应枚举；编码为空时返回 null（表示不按状态过滤），未知编码抛
     *         {@link IllegalArgumentException}
     */
    public static DocumentParseStatus fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        for (DocumentParseStatus status : values()) {
            if (status.name().equals(normalized)) {
                return status;
            }
        }
        throw new IllegalArgumentException("未知文档解析状态: " + code);
    }
}
