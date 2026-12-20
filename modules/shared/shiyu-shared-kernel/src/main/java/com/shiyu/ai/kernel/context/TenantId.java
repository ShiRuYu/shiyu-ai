package com.shiyu.ai.kernel.context;

import java.io.Serializable;

/**
 * 租户标识的强类型包装，数据隔离的作用域键；值必须为正。
 *
 * @param value 租户主键
 */
public record TenantId(long value) implements Serializable {

    public TenantId {
        if (value <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
    }
}
