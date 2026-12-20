package com.shiyu.ai.iam.implementation.port.repository;

import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;
import com.shiyu.ai.kernel.context.TenantId;

/**
 * 租户与角色的只读查询仓储，供身份与授权流程定位租户及其角色；
 * 查询跨租户执行，角色按所属租户过滤，不受当前租户作用域自动过滤的限制。
 */
public interface TenantRoleRepository {
    /**
     * 跨租户按主键读取租户。
     *
     * @param tenantId 目标租户标识，须为正数
     * @return 租户信息；不存在时返回 null
     */
    TenantBO selectTenantById(TenantId tenantId);

    /**
     * 跨租户按主键读取角色，不校验所属租户、启用状态与删除标记。
     *
     * @param roleId 角色主键
     * @return 角色信息；不存在时返回 null
     */
    RoleBO selectRoleById(Long roleId);

    /**
     * 在指定租户内按编码查询启用（status=1）且未删除的角色，多条匹配时取主键最小者。
     *
     * @param tenantId 角色所属租户
     * @param roleCode 角色编码；为空白时直接返回 null
     * @return 匹配的角色；无匹配时返回 null
     */
    RoleBO selectEnabledRoleByCode(TenantId tenantId, String roleCode);

    /**
     * 查询指定租户的超级管理员角色：编码为 tenant_super 或 super、启用且未删除，
     * 多条匹配时取主键最小者。
     *
     * @param tenantId 角色所属租户
     * @return 超级管理员角色；该租户未配置时返回 null
     */
    RoleBO selectTenantSuperRole(TenantId tenantId);

    /**
     * 跨租户按主键取租户名称。
     *
     * @param tenantId 目标租户标识，须为正数
     * @return 租户名称；租户不存在时返回 "Unknown"
     */
    String selectTenantNameById(TenantId tenantId);
}
