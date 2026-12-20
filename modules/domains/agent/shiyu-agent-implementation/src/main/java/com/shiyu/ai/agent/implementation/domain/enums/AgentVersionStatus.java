package com.shiyu.ai.agent.implementation.domain.enums;

import com.shiyu.ai.common.foundation.enums.IntEnum;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;

/**
 * Agent 版本状态的持久化编码：0 草稿（可编辑）、1 已发布（可被加载运行）、
 * 2 已归档；只有已发布版本能进入运行时。
 */
@Getter
@AllArgsConstructor
public enum AgentVersionStatus implements IntEnum {
    DRAFT(0, "草稿"),
    PUBLISHED(1, "已发布"),
    ARCHIVED(2, "已归档");

    /** 持久化状态编码。 */
    private final Integer code;
    /** 状态中文说明。 */
    private final String desc;

    /**
     * 按持久化编码反查版本状态。
     *
     * @param code 状态编码
     * @return 对应状态；编码为 null 或未知时返回 null
     */
    public static AgentVersionStatus fromCode(Integer code) {
        return Arrays.stream(values())
                .filter(e -> e.getCode().equals(code))
                .findFirst()
                .orElse(null);
    }
}
