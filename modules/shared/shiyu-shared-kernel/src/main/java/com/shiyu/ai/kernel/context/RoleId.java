package com.shiyu.ai.kernel.context;

import java.io.Serializable;

/**
 * 角色标识的强类型包装，避免与用户/租户标识混传；值必须为正。
 *
 * @param value 角色主键
 */
public record RoleId(long value) implements Serializable {

    public RoleId {
        if (value <= 0) {
            throw new IllegalArgumentException("roleId must be positive");
        }
    }
}
