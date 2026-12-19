package com.shiyu.ai.education.implementation.domain;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 学习记录类型。code 与 EDU_STUDY_RECORD.RECORD_TYPE 的存量字符串一一对应，常量名必须与 code
 * 保持一致：持久化与 DTO 转换经 MapStruct 隐式 String↔枚举转换（valueOf/name），改名即改库中取值。
 * 与题目用途 {@link QuestionPurpose} 是不同概念，PRACTICE 仅为同名。
 */
@Getter
@AllArgsConstructor
public enum RecordType {
    LEARN("LEARN", "学习"),
    PRACTICE("PRACTICE", "练习"),
    REVIEW("REVIEW", "复习"),
    EXAM("EXAM", "考试");

    /** 与数据库 RECORD_TYPE 列及对外 JSON 中 recordType 字段一致的编码。 */
    private final String code;
    /** 中文名称，仅用于展示与日志。 */
    private final String name;

    /**
     * 按编码解析学习记录类型，忽略首尾空白与大小写。
     *
     * @param code 数据库或入参中的学习记录类型编码
     * @return 对应学习记录类型
     * @throws IllegalArgumentException 编码为空或不在已知类型内时抛出，不做兜底猜测
     */
    public static RecordType fromCode(String code) {
        if (code != null) {
            String normalized = code.strip().toUpperCase(java.util.Locale.ROOT);
            for (RecordType type : values()) {
                if (type.code.equals(normalized)) return type;
            }
        }
        throw new IllegalArgumentException("未知学习记录类型: " + code);
    }
}
