package com.shiyu.ai.kernel.context;

import java.io.Serializable;

/**
 * 用户标识的强类型包装，避免与租户/角色标识混传；值必须为正。
 *
 * @param value 用户主键
 */
public record UserId(long value) implements Serializable {

    public UserId {
        if (value <= 0) {
            throw new IllegalArgumentException("userId must be positive");
        }
    }
}
