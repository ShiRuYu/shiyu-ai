package com.shiyu.ai.common.foundation.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 通用启停/删除状态：1 正常、0 停用、2 删除，code 为落库值。
 */
@Getter
@AllArgsConstructor
public enum CommonStatusEnum {
    /** 正常 */
    OK("1", "正常"),
    /** 停用 */
    DISABLE("0", "停用"),
    /** 删除 */
    DELETED("2", "删除");

    /** 状态编码（落库值）。 */
    private final String code;
    /** 状态说明。 */
    private final String info;
}
