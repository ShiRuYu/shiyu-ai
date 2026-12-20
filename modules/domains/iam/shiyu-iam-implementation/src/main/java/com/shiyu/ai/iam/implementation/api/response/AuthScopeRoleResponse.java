package com.shiyu.ai.iam.implementation.api.response;

import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

/**
 * 用户在某租户作用域内的一条角色分配记录：用户、租户、角色三元组及其状态与删除标志。
 */
@Data
@AutoMapper(target = UserScopeRoleBO.class)
public class AuthScopeRoleResponse {
    /**
     * 被授予角色的用户 ID。
     */
    private Long userId;
    /**
     * 角色生效的租户作用域 ID。
     */
    private Long tenantId;
    /**
     * 被授予的角色 ID。
     */
    private Long roleId;
    /**
     * 分配状态：1 有效，0 停用。
     */
    private Integer status;
    /**
     * 逻辑删除标志：0 未删除，1 已删除。
     */
    private Integer delFlag;
}
