package com.shiyu.ai.iam.implementation.api.response;

import com.shiyu.ai.iam.implementation.domain.model.TenantBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

/**
 * 认证上下文中租户的精简返回视图，只含名称、状态与删除标志，用于判断租户是否可用。
 */
@Data
@AutoMapper(target = TenantBO.class)
public class AuthTenantResponse {
    /**
     * 租户 ID。
     */
    private Long id;
    /**
     * 租户名称。
     */
    private String name;
    /**
     * 启用状态：1 启用，0 停用。
     */
    private Integer status;
    /**
     * 逻辑删除标志：0 未删除，1 已删除。
     */
    private Integer delFlag;
}
