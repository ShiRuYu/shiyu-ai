package com.shiyu.ai.common.foundation.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;

/**
 * 排序方向：code 为前端传入编码，sqlKeyword 为 SQL 排序关键字。
 */
@Getter
@AllArgsConstructor
public enum SortDirectionEnum {
    ASC("asc", "ASC"), // 升序
    DESC("desc", "DESC"); // 降序

    /** 方向编码 asc/desc。 */
    private final String code;
    /** SQL 排序关键字 ASC/DESC。 */
    private final String sqlKeyword;

    /**
     * 按编码解析排序方向（不区分大小写）；未知或空编码回退为降序 DESC。
     *
     * @param code 方向编码 asc/desc
     * @return 对应方向，未知时为 DESC
     */
    public static SortDirectionEnum fromCode(String code) {
        return Arrays.stream(values())
                .filter(direction -> direction.getCode().equalsIgnoreCase(code))
                .findFirst()
                .orElse(SortDirectionEnum.DESC); // 默认为 DESC
    }
}
