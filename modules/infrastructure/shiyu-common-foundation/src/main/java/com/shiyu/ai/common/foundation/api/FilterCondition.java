package com.shiyu.ai.common.foundation.api;

import com.shiyu.ai.common.foundation.enums.FilterOperatorEnum;

import lombok.Data;

/**
 * 单个动态过滤条件：字段名、比较操作符与比较值，由查询层翻译为 WHERE 条件。
 */
@Data
public class FilterCondition {
    /** 过滤字段名 */
    private String field;

    /** 过滤操作符 (eq, ne, gt, ge, lt, le, like, in 等) */
    private FilterOperatorEnum operator;

    /** 过滤值 */
    private Object value;

    /**
     * 无参构造，供框架绑定后逐字段赋值。
     */
    public FilterCondition() {}

    /**
     * 以已解析的操作符枚举构造过滤条件。
     *
     * @param field 过滤字段名
     * @param operator 比较操作符
     * @param value 比较值；in/not_in 时为集合，is_null/is_not_null 时忽略
     */
    public FilterCondition(String field, FilterOperatorEnum operator, Object value) {
        this.field = field;
        this.operator = operator;
        this.value = value;
    }

    /**
     * 以操作符编码构造过滤条件，编码经 {@link FilterOperatorEnum#fromCode} 解析。
     *
     * @param field 过滤字段名
     * @param operatorCode 操作符编码，如 eq、like、in（不区分大小写）
     * @param value 比较值
     * @throws IllegalArgumentException operatorCode 不是已知操作符编码时抛出
     */
    public FilterCondition(String field, String operatorCode, Object value) {
        this.field = field;
        this.operator = FilterOperatorEnum.fromCode(operatorCode);
        this.value = value;
    }
}
