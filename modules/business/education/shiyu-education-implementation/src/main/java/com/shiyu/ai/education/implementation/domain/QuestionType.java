package com.shiyu.ai.education.implementation.domain;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 题目类型。code 与 EDU_QUESTION.TYPE 的存量字符串一一对应，常量名必须与 code 保持一致：
 * 持久化与 DTO 转换经 MapStruct 隐式 String↔枚举转换（valueOf/name），改名即改库中取值。
 */
@Getter
@AllArgsConstructor
public enum QuestionType {
    CHOICE("CHOICE", "选择题"),
    FILL("FILL", "填空题"),
    SOLVE("SOLVE", "解答题"),
    JUDGE("JUDGE", "判断题"),
    ESSAY("ESSAY", "论述题"),
    EXPERIMENT("EXPERIMENT", "实验题");

    /** 与数据库 TYPE 列及对外 JSON 中 type 字段一致的编码。 */
    private final String code;
    /** 中文名称，仅用于展示与日志。 */
    private final String name;

    /**
     * 按编码解析题型，忽略首尾空白与大小写。
     *
     * @param code 数据库或入参中的题型编码
     * @return 对应题型
     * @throws IllegalArgumentException 编码为空或不在已知题型内时抛出，不做兜底猜测
     */
    public static QuestionType fromCode(String code) {
        if (code != null) {
            String normalized = code.strip().toUpperCase(java.util.Locale.ROOT);
            for (QuestionType type : values()) {
                if (type.code.equals(normalized)) return type;
            }
        }
        throw new IllegalArgumentException("未知题目类型: " + code);
    }
}
