package com.shiyu.ai.iam.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.ScopeTenantEntity;
import com.shiyu.ai.iam.implementation.domain.model.RoleScopeAuthCodeBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 角色-权限码关系表 {@code auth_role_scope_auth_code} 的持久化对象，与 {@link RoleScopeAuthCodeBO} 双向映射：
 * {@code tenantId}（继承自 ScopeTenantEntity）为授权作用域租户，{@code roleId}/{@code authCodeId} 分别指向角色与权限码。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("auth_role_scope_auth_code")
@AutoMapper(target = RoleScopeAuthCodeBO.class, reverseConvertGenerate = true)
public class RoleScopeAuthCodeDO extends ScopeTenantEntity {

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
