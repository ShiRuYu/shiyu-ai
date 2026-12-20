package com.shiyu.ai.iam.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Table;
import com.shiyu.ai.common.mybatis.model.ScopeTenantEntity;
import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 用户-角色关系表 {@code auth_user_scope_role} 的持久化对象，与 {@link UserScopeRoleBO} 双向映射：
 * {@code tenantId}（继承自 ScopeTenantEntity）为归属作用域租户，{@code userId}/{@code roleId} 分别指向用户与角色，
 * 表示该用户在该租户下拥有此角色。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Table("auth_user_scope_role")
@AutoMapper(target = UserScopeRoleBO.class, reverseConvertGenerate = true)
public class UserScopeRoleDO extends ScopeTenantEntity {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /**
     * 用户标识。
     */
    private Long userId;

    /**
     * 角色标识。
     */
    private Long roleId;
}
