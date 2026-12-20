package com.shiyu.ai.iam.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.TenantModel;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 用户-角色归属关系：{@code tenantId}（继承自 TenantModel）为归属发生的作用域租户，
 * {@code userId} 指向用户、{@code roleId} 指向角色，表示该用户在该租户下拥有此角色；
 * 同一用户可在不同租户下拥有不同角色。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class UserScopeRoleBO extends TenantModel {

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
