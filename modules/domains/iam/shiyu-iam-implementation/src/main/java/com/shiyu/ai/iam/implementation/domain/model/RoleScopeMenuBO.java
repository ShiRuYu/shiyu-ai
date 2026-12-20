package com.shiyu.ai.iam.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 角色-菜单授权关系：{@code tenantId}（继承自 TenantModel）为授权发生的作用域租户，
 * {@code roleId} 指向角色、{@code menuId} 指向菜单节点，表示该角色在该租户作用域下可见此菜单。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RoleScopeMenuBO extends TenantModel {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 角色标识。
     */
    private Long roleId;

    /**
     * 菜单标识，指向被授予/关联的菜单节点。
     */
    private Long menuId;
}
