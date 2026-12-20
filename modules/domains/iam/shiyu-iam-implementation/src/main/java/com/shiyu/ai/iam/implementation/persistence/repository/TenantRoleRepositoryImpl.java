package com.shiyu.ai.iam.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.mybatis.tenant.TenantQueryExecutor;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.RoleDO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.TenantDO;
import com.shiyu.ai.iam.implementation.persistence.mapper.RoleMapper;
import com.shiyu.ai.iam.implementation.persistence.mapper.TenantMapper;
import com.shiyu.ai.kernel.context.TenantId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

/**
 * 租户与角色查阅仓储实现：按 ID 查租户及其名称、按 ID 查角色、按租户与角色编码查启用中的角色、
 * 查租户的超级角色，供租户上下文解析与角色校验使用；只读，不写数据。
 */
@Component
public class TenantRoleRepositoryImpl
        implements com.shiyu.ai.iam.implementation.port.repository.TenantRoleRepository {

    /**
     * 租户映射器，表示当前对象中的对应属性。
     */
    @Resource private TenantMapper tenantMapper;

    /**
     * 角色映射器，表示当前对象中的对应属性。
     */
    @Resource private RoleMapper roleMapper;

    public TenantBO selectTenantById(TenantId tenantId) {
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(
                        () -> tenantMapper.selectOneById(requireTenant(tenantId))),
                TenantBO.class);
    }

    public RoleBO selectRoleById(Long roleId) {
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(() -> roleMapper.selectOneById(roleId)),
                RoleBO.class);
    }

    @Override
    public RoleBO selectEnabledRoleByCode(TenantId tenantId, String roleCode) {
        long tenantValue = requireTenant(tenantId);
        if (roleCode == null || roleCode.isBlank()) {
            return null;
        }
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(
                        () ->
                                roleMapper.selectOneByQuery(
                                        QueryWrapper.create()
                                                .where(RoleDO::getTenantId)
                                                .eq(tenantValue)
                                                .and(RoleDO::getCode)
                                                .eq(roleCode)
                                                .and(RoleDO::getStatus)
                                                .eq(1)
                                                .and(RoleDO::getDelFlag)
                                                .eq(0)
                                                .orderBy(RoleDO::getId, true))),
                RoleBO.class);
    }

    @Override
    public RoleBO selectTenantSuperRole(TenantId tenantId) {
        long tenantValue = requireTenant(tenantId);
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(
                        () ->
                                roleMapper.selectOneByQuery(
                                        QueryWrapper.create()
                                                .where(RoleDO::getTenantId)
                                                .eq(tenantValue)
                                                .and(RoleDO::getCode)
                                                .in("tenant_super", "super")
                                                .and(RoleDO::getStatus)
                                                .eq(1)
                                                .and(RoleDO::getDelFlag)
                                                .eq(0)
                                                .orderBy(RoleDO::getId, true))),
                RoleBO.class);
    }

    public String selectTenantNameById(TenantId tenantId) {
        TenantDO tenant =
                TenantQueryExecutor.readAcrossTenants(
                        () -> tenantMapper.selectOneById(requireTenant(tenantId)));
        return tenant != null ? tenant.getName() : "Unknown";
    }

    private static long requireTenant(TenantId tenantId) {
        if (tenantId == null || tenantId.value() <= 0) {
            throw new IllegalArgumentException("tenantId is required for tenant role query");
        }
        return tenantId.value();
    }
}
