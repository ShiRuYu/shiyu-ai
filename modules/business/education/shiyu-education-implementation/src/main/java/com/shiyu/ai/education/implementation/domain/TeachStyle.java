package com.shiyu.ai.education.implementation.domain;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 学生辅导讲解风格。code 是请求入参及提示词中使用的原样字符串（小写），不落库。
 */
@Getter
@AllArgsConstructor
public enum TeachStyle {
    TEXTUAL("textual", "文字讲解"),
    VISUAL("visual", "图示讲解"),
    INTERACTIVE("interactive", "互动讲解");

    /** 请求入参 style 与提示词中使用的风格编码。 */
    private final String code;
    /** 中文名称，仅用于展示与日志。 */
    private final String name;

    /**
     * 按编码解析讲解风格，忽略首尾空白与大小写。
     *
     * @param code 请求入参中的风格编码
     * @return 对应风格
     * @throws IllegalArgumentException 编码为空或不在已知风格内时抛出
     */
    public static TeachStyle fromCode(String code) {
        if (code != null) {
            String normalized = code.strip().toLowerCase(java.util.Locale.ROOT);
            for (TeachStyle style : values()) {
                if (style.code.equals(normalized)) return style;
            }
        }
        throw new IllegalArgumentException("未知讲解风格: " + code);
    }
}
