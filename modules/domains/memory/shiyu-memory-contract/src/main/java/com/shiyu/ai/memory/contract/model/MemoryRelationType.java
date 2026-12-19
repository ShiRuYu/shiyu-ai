package com.shiyu.ai.memory.contract.model;

import java.util.Locale;

/**
 * 记忆图边关系类型。
 *
 * <p>持久化与 API 编码为小写字符串（{@code about}/{@code causes} 等），与枚举名严格一致：
 * 常量名刻意取小写，使 {@link #name()} 即编码本身，DB 存量值与 JSON 输出均不发生变化，
 * 契约模块也无需引入序列化框架注解。取值来自生产方的实际写入：
 * 时序边 {@code after}/{@code before}、实体边 {@code about}、语义边 {@code similar}、
 * 因果边 {@code causes}。
 */
public enum MemoryRelationType {
    after,
    before,
    about,
    similar,
    causes;

    /**
     * 返回持久化与 API 使用的关系类型编码。
     *
     * @return 小写编码，与枚举名一致
     */
    public String code() {
        return name();
    }

    /**
     * 按编码解析关系类型，忽略大小写与首尾空白。
     *
     * @param code 持久化或 API 传入的关系类型编码
     * @return 对应枚举；编码为空或未知时抛 {@link IllegalArgumentException}
     */
    public static MemoryRelationType fromCode(String code) {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("memory relation type is required");
        }
        String normalized = code.trim().toLowerCase(Locale.ROOT);
        for (MemoryRelationType type : values()) {
            if (type.name().equals(normalized)) {
                return type;
            }
        }
        throw new IllegalArgumentException("未知记忆关系类型: " + code);
    }
}
