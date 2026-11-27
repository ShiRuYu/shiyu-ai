package com.shiyu.ai.model.contract.model;

import java.util.Locale;

/**
 * 模型平台代码：平台在数据库、配置与图配置里的统一标识。
 *
 * <p>与 {@code PlatformAdapterType}（接口协议）是两个概念：一个平台代码对应一种计费与配置来源，
 * 多个平台代码可以共享同一种接口协议（例如 DEEPSEEK、OPENAI、OPENROUTER、SILICON_FLOW 都是
 * OPENAI_COMPATIBLE）。平台代码的字符串值与数据库 {@code model_ai_platform.code}、
 * 图配置里的 {@code platform} 字段以及 seed 数据保持一致，改名即改数据契约。
 */
public enum PlatformCode {
    OPENAI("OPENAI"),
    DEEPSEEK("DEEPSEEK"),
    OPENROUTER("OPENROUTER"),
    SILICON_FLOW("SILICON_FLOW"),
    OLLAMA("OLLAMA");

    private final String code;

    PlatformCode(String code) {
        this.code = code;
    }

    /** 平台代码字符串，与数据库及图配置里的写法一致。 */
    public String code() {
        return code;
    }

    /** 大小写不敏感的相等判断，用于比对外部传入的平台代码。 */
    public boolean matches(String other) {
        return other != null && code.equalsIgnoreCase(other);
    }

    /**
     * 按代码解析；未知代码返回 {@code null}，不抛异常。
     *
     * <p>平台代码来自数据库，库里可以先于代码出现新平台；调用方按“未知平台”处理
     * （例如跳过外部密钥填充），而不是让一次未知代码打断整个流程。
     */
    public static PlatformCode parse(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        for (PlatformCode value : values()) {
            if (value.code.equals(normalized)) {
                return value;
            }
        }
        return null;
    }
}
