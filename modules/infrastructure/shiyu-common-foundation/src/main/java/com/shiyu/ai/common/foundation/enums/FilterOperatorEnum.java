package com.shiyu.ai.common.foundation.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;

/**
 * 动态过滤操作符：code 为前端传入编码，sqlOperator 为翻译后的 SQL 运算符。
 */
@Getter
@AllArgsConstructor
public enum FilterOperatorEnum {
    EQ("eq", "="), // 等于
    NE("ne", "!="), // 不等于
    GT("gt", ">"), // 大于
    GE("ge", ">="), // 大于等于
    LT("lt", "<"), // 小于
    LE("le", "<="), // 小于等于
    LIKE("like", "LIKE"), // 模糊匹配
    IN("in", "IN"), // 包含
    NOT_IN("not_in", "NOT IN"), // 不包含
    IS_NULL("is_null", "IS NULL"), // 为空
    IS_NOT_NULL("is_not_null", "IS NOT NULL"); // 不为空

    /** 操作符编码，如 eq、like、in。 */
    private final String code;
    /** 翻译后的 SQL 运算符，如 =、LIKE、IN。 */
    private final String sqlOperator;

    /**
     * 按编码解析过滤操作符（不区分大小写）。
     *
     * @param code 操作符编码，如 eq、like、not_in
     * @return 对应操作符
     * @throws IllegalArgumentException 编码未知时抛出
     */
    public static FilterOperatorEnum fromCode(String code) {
        return Arrays.stream(values())
                .filter(operator -> operator.getCode().equalsIgnoreCase(code))
                .findFirst()
                .orElseThrow(
                        () -> new IllegalArgumentException("Unknown filter operator: " + code));
    }
}
