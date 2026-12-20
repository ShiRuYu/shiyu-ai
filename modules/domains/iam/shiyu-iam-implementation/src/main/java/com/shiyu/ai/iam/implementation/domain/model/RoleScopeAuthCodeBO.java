package com.shiyu.ai.iam.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 角色-权限码授权关系：{@code tenantId}（继承自 TenantModel）为授权发生的作用域租户，
 * {@code roleId} 指向角色、{@code authCodeId} 指向权限码，表示该角色在该租户作用域下持有此权限码。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class RoleScopeAuthCodeBO extends TenantModel {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 角色标识。
     */
    private Long roleId;

    /**
     * 权限码标识，指向被授予的 auth code。
     */
    private Long authCodeId;
}
