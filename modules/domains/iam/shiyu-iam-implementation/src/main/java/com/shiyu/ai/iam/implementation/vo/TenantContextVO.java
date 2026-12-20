package com.shiyu.ai.iam.implementation.vo;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * 子租户上下文项：用户可进入的某个子租户及其在该租户内的角色编码，用于租户切换列表。
 */
@Data
@Builder
public class TenantContextVO implements Serializable {

    /**
     * 序列化版本号。
     */
    private static final long serialVersionUID = 1L;

    /** 租户ID */
    private Long tenantId;

    /** 租户名称 */
    private String tenantName;

    /** 角色编码 */
    private String roleCode;
}
