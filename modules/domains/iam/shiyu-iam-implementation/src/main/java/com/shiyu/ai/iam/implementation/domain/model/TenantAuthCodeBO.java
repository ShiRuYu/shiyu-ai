package com.shiyu.ai.iam.implementation.domain.model;

import lombok.Data;

/**
 * 租户-权限码可用范围关系：{@code tenantId} 指向租户、{@code authCodeId} 指向全局权限码，
 * {@code status} 控制该权限码对该租户是否启用；角色授权只能在此可用范围内选取。
 */
@Data
public class TenantAuthCodeBO {
    /**
     * 所属租户标识。
     */
    private Long tenantId;
    /**
     * 权限码标识，指向被授予的 auth code。
     */
    private Long authCodeId;
    /**
     * 状态：1 启用/生效，0 停用/失效。
     */
    private Integer status;
}
