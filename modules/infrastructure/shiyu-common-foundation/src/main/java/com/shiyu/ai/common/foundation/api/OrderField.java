package com.shiyu.ai.common.foundation.api;

import com.shiyu.ai.common.foundation.enums.SortDirectionEnum;

import lombok.Data;

/**
 * 单个排序字段：列名与排序方向，多个实例按列表顺序组成多字段排序。
 */
@Data
public class OrderField {
    /** 排序字段名 */
    private String column;

    /** 排序方向 (asc/desc) */
    private SortDirectionEnum direction;

    /**
     * 无参构造，供框架绑定后逐字段赋值。
     */
    public OrderField() {}

    /**
     * 以已解析的方向枚举构造排序字段。
     *
     * @param column 排序列名
     * @param direction 排序方向
     */
    public OrderField(String column, SortDirectionEnum direction) {
        this.column = column;
        this.direction = direction;
    }

    /**
     * 以方向编码构造排序字段；未知编码由 {@link SortDirectionEnum#fromCode} 回退为降序。
     *
     * @param column 排序列名
     * @param directionCode 方向编码 asc/desc（不区分大小写）
     */
    public OrderField(String column, String directionCode) {
        this.column = column;
        this.direction = SortDirectionEnum.fromCode(directionCode);
    }
}
