package com.shiyu.ai.iam.implementation.persistence.dataobject;

import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Table;
import com.shiyu.ai.iam.implementation.domain.model.TenantMenuBO;

import io.github.linpeilie.annotations.AutoMapper;

import lombok.Data;

/**
 * 租户-菜单关系表 {@code auth_tenant_menu} 的持久化对象，与 {@link TenantMenuBO} 双向映射：
 * {@code tenantId}/{@code menuId} 分别指向租户与菜单节点，{@code status} 控制该菜单对该租户是否启用。
 */
@Data
@Table("auth_tenant_menu")
@AutoMapper(target = TenantMenuBO.class, reverseConvertGenerate = true)
public class TenantMenuDO {
    /**
     * 所属租户标识。
     */
    @Column(tenantId = true)
    private Long tenantId;
    /**
     * 菜单标识，指向被授予/关联的菜单节点。
     */
    private Long menuId;
    /**
     * 状态：1 启用/生效，0 停用/失效。
     */
    private Integer status;
}
