package com.shiyu.ai.iam.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.iam.implementation.domain.model.TenantAuthCodeBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

/**
 * 租户-权限码关系表 {@code auth_tenant_auth_code} 的持久化对象，与 {@link TenantAuthCodeBO} 双向映射：
 * {@code tenantId}/{@code authCodeId} 分别指向租户与全局权限码，{@code status} 控制该权限码对该租户是否启用。
 */
@Data
@Table("auth_tenant_auth_code")
@AutoMapper(target = TenantAuthCodeBO.class, reverseConvertGenerate = true)
public class TenantAuthCodeDO {
    /**
     * 所属租户标识。
     */
    @Column(tenantId = true)
    private Long tenantId;
    /**
     * 权限码标识，指向被授予的 auth code。
     */
    private Long authCodeId;
    /**
     * 状态：1 启用/生效，0 停用/失效。
     */
    private Integer status;
}
