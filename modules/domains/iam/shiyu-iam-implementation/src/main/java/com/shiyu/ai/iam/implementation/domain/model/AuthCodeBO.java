package com.shiyu.ai.iam.implementation.domain.model;

import com.shiyu.ai.common.foundation.domain.BaseEntity;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;

/**
 * 权限码领域对象：{@code code} 为鉴权时比对的权限编码、{@code name} 为展示名。
 * 权限码本身全局定义、不带租户归属；某租户可用的权限码范围由 {@link TenantAuthCodeBO} 表达，
 * 某角色实际持有的权限码由 {@link RoleScopeAuthCodeBO} 表达。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AuthCodeBO extends BaseEntity {

    /**
     * 序列化版本号，固定为 1L。
     */
    @Serial private static final long serialVersionUID = 1L;

    /** 权限码 ID */
    private Long id;

    /** 权限编码 */
    private String code;

    /** 权限名称 */
    private String name;
}
