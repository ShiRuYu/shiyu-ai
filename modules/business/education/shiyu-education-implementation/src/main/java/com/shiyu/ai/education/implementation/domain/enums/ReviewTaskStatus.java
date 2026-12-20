package com.shiyu.ai.education.implementation.domain.enums;

import com.shiyu.ai.common.foundation.enums.IntEnum;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;

/**
 * 复习任务状态码，落库于 ReviewTaskBO.status：0 待复习、1 复习中、2 已完成、3 未通过、4 已过期。
 */
@Getter
@AllArgsConstructor
public enum ReviewTaskStatus implements IntEnum {
    PENDING(0, "待复习"),
    IN_REVIEW(1, "复习中"),
    COMPLETED(2, "已完成"),
    FAILED(3, "未通过"),
    OVERDUE(4, "已过期");

    /** 落库编码。 */
    private final Integer code;
    /** 中文文案，展示用。 */
    private final String desc;

    /**
     * 按状态编码反查枚举。无匹配编码（含传入 null）时返回 null，调用方需判空。
     *
     * @param code 落库的状态编码。
     * @return 编码对应的状态；无匹配时返回 null。
     */
    public static ReviewTaskStatus fromCode(Integer code) {
        return Arrays.stream(values())
                .filter(e -> e.getCode().equals(code))
                .findFirst()
                .orElse(null);
    }
}
