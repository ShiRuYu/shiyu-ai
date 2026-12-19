package com.shiyu.ai.education.implementation.domain;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 题目用途，决定答案可见性：PRACTICE 的答案可返回给学生，EXAM_PRIVATE 的答案须保密。
 * code 与 EDU_QUESTION.PURPOSE 的存量字符串一一对应，常量名必须与 code 保持一致：
 * 持久化与 DTO 转换经 MapStruct 隐式 String↔枚举转换（valueOf/name），改名即改库中取值。
 */
@Getter
@AllArgsConstructor
public enum QuestionPurpose {
    PRACTICE("PRACTICE", "公开练习"),
    EXAM_PRIVATE("EXAM_PRIVATE", "考试保密");

    /** 与数据库 PURPOSE 列及对外 JSON 中 purpose 字段一致的编码。 */
    private final String code;
    /** 中文名称，仅用于展示与日志。 */
    private final String name;

    /**
     * 按编码解析用途，忽略首尾空白与大小写。
     *
     * @param code 数据库或入参中的用途编码
     * @return 对应用途
     * @throws IllegalArgumentException 编码为空或不在已知用途内时抛出，不做兜底猜测
     */
    public static QuestionPurpose fromCode(String code) {
        if (code != null) {
            String normalized = code.strip().toUpperCase(java.util.Locale.ROOT);
            for (QuestionPurpose purpose : values()) {
                if (purpose.code.equals(normalized)) return purpose;
            }
        }
        throw new IllegalArgumentException("未知题目用途: " + code);
    }
}
