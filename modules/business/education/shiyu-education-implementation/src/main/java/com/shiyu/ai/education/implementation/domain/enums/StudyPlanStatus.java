package com.shiyu.ai.education.implementation.domain.enums;

import com.shiyu.ai.common.foundation.enums.IntEnum;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;

/**
 * 学习计划状态码，落库于 StudyPlanBO.status：0 进行中（ACTIVE）、1 已完成、2 已放弃；查进行中计划即按 0 筛选。
 */
@Getter
@AllArgsConstructor
public enum StudyPlanStatus implements IntEnum {
    ACTIVE(0, "进行中"),
    COMPLETED(1, "已完成"),
    ABANDONED(2, "已放弃");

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
    public static StudyPlanStatus fromCode(Integer code) {
        return Arrays.stream(values())
                .filter(e -> e.getCode().equals(code))
                .findFirst()
                .orElse(null);
    }
}
