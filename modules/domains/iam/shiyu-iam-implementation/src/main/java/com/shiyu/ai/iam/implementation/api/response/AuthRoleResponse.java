package com.shiyu.ai.iam.implementation.api.response;

import com.shiyu.ai.iam.implementation.domain.model.RoleBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

/**
 * 认证上下文中角色的精简返回视图：只带归属租户、编码、状态与删除标志，供权限判定与角色切换使用。
 */
@Data
@AutoMapper(target = RoleBO.class)
public class AuthRoleResponse {
    /**
     * 角色 ID。
     */
    private Long id;
    /**
     * 角色归属租户 ID，角色只在该租户内生效。
     */
    private Long tenantId;
    /**
     * 角色编码，如超级管理员等内置角色的标识。
     */
    private String code;
    /**
     * 启用状态：1 启用，0 停用。
     */
    private Integer status;
    /**
     * 逻辑删除标志：0 未删除，1 已删除。
     */
    private Integer delFlag;
}
