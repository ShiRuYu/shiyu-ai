package com.shiyu.ai.iam.implementation.domain.model;

import lombok.Data;

/**
 * 租户-菜单可用范围关系：{@code tenantId} 指向租户、{@code menuId} 指向菜单节点，
 * {@code status} 控制该菜单对该租户是否启用；角色的菜单授权只能在此可用范围内选取。
 */
@Data
public class TenantMenuBO {
    /**
     * 所属租户标识。
     */
    private Long tenantId;
    /**
     * 菜单标识，指向被授予/关联的菜单节点。
     */
    private Long menuId;
    /**
     * 状态：1 启用/生效，0 停用/失效。
     */
    private Integer status;
}
