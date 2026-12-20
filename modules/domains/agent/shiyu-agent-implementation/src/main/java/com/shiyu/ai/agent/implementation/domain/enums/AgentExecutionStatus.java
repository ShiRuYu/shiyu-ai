package com.shiyu.ai.agent.implementation.domain.enums;

import com.shiyu.ai.common.foundation.enums.IntEnum;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Arrays;

/**
 * Agent 执行状态的持久化编码：0 运行中、1 成功、2 失败、3 已暂停、4 已取消，
 * 执行历史与节点执行记录均以此编码落库。
 */
@Getter
@AllArgsConstructor
public enum AgentExecutionStatus implements IntEnum {
    RUNNING(0, "运行中"),
    SUCCESS(1, "成功"),
    FAILED(2, "失败"),
    PAUSED(3, "已暂停"),
    CANCELLED(4, "已取消");

    /** 持久化状态编码。 */
    private final Integer code;
    /** 状态中文说明。 */
    private final String desc;

    /**
     * 按持久化编码反查执行状态。
     *
     * @param code 状态编码
     * @return 对应状态；编码为 null 或未知时返回 null
     */
    public static AgentExecutionStatus fromCode(Integer code) {
        return Arrays.stream(values())
                .filter(e -> e.getCode().equals(code))
                .findFirst()
                .orElse(null);
    }
}
