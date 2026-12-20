package com.shiyu.ai.iam.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.ScopeTenantEntity;
import com.shiyu.ai.iam.implementation.domain.model.RoleScopeMenuBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 角色-菜单关系表 {@code auth_role_scope_menu} 的持久化对象，与 {@link RoleScopeMenuBO} 双向映射：
 * {@code tenantId}（继承自 ScopeTenantEntity）为授权作用域租户，{@code roleId}/{@code menuId} 分别指向角色与菜单节点。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("auth_role_scope_menu")
@AutoMapper(target = RoleScopeMenuBO.class, reverseConvertGenerate = true)
public class RoleScopeMenuDO extends ScopeTenantEntity {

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
