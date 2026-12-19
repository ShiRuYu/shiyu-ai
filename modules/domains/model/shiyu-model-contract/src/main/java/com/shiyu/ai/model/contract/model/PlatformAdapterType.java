package com.shiyu.ai.model.contract.model;

import java.util.Locale;

/**
 * 定义 平台 Adapter Type 可用的枚举值及其业务语义。
 */
public enum PlatformAdapterType {
    OPENAI_COMPATIBLE,
    OLLAMA;

    /**
     * 把配置中的协议名解析为枚举，大小写不敏感、忽略首尾空白；
     * 未配置（null 或空白）时默认按 OpenAI 兼容协议处理。
     *
     * @param value 平台配置里的接口协议名，如 OPENAI_COMPATIBLE、OLLAMA
     * @return 对应的协议枚举；value 为空时返回 OPENAI_COMPATIBLE
     * @throws IllegalArgumentException value 非空但不是已知协议名
     */
    public static PlatformAdapterType parse(String value) {
        if (value == null || value.isBlank()) {
            return OPENAI_COMPATIBLE;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("不支持的平台接口协议：" + value, ex);
        }
    }
}
