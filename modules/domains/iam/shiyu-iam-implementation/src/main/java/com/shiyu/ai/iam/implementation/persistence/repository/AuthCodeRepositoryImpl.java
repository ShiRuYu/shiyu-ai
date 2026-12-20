package com.shiyu.ai.iam.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.iam.implementation.domain.model.AuthCodeBO;
import com.shiyu.ai.iam.implementation.domain.model.RoleScopeAuthCodeBO;
import com.shiyu.ai.iam.implementation.domain.model.TenantAuthCodeBO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.AuthCodeDO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.RoleScopeAuthCodeDO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.TenantAuthCodeDO;
import com.shiyu.ai.iam.implementation.persistence.mapper.AuthCodeMapper;
import com.shiyu.ai.iam.implementation.persistence.mapper.RoleScopeAuthCodeMapper;
import com.shiyu.ai.iam.implementation.persistence.mapper.TenantAuthCodeMapper;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 权限码仓储实现：经 AuthCodeMapper 维护全局权限码定义（增改、按 ID 查、code 唯一性校验），
 * 经 TenantAuthCodeMapper 维护租户可用范围（可用性判断、启用链接计数、授权增删），
 * 经 RoleScopeAuthCodeMapper 维护角色持有关系（批量授权、按角色/租户/权限码删除、是否仍有角色引用）；
 * 查询结果统一转 AuthCodeBO 返回。
 */
@Component
public class AuthCodeRepositoryImpl
        implements com.shiyu.ai.iam.implementation.port.repository.AuthCodeRepository {

    /**
     * 权限码表 MyBatis 映射器。
     */
    @Resource private AuthCodeMapper authCodeMapper;

    /**
     * 角色-权限码关系表 MyBatis 映射器。
     */
    @Resource private RoleScopeAuthCodeMapper roleScopeAuthCodeMapper;

    /**
     * 租户-权限码关系表 MyBatis 映射器。
     */
    @Resource private TenantAuthCodeMapper tenantAuthCodeMapper;

    @Override
    public List<AuthCodeBO> selectByTenantId(TenantId tenantId) {
        long tenantValue = requireTenant(tenantId);
        List<Long> ids =
                tenantAuthCodeMapper
                        .selectListByQuery(
                                QueryWrapper.create()
                                        .eq(TenantAuthCodeDO::getTenantId, tenantValue)
                                        .eq(TenantAuthCodeDO::getStatus, 1))
                        .stream()
                        .map(TenantAuthCodeDO::getAuthCodeId)
                        .toList();
        if (ids.isEmpty()) return List.of();
        return MapstructUtils.convert(
                authCodeMapper.selectListByQuery(
                        QueryWrapper.create()
                                .in(AuthCodeDO::getId, ids)
                                .eq(AuthCodeDO::getStatus, 1)
                                .eq(AuthCodeDO::getDelFlag, 0)),
                AuthCodeBO.class);
    }

    @Override
    public List<AuthCodeBO> selectByRoleIdAndTenantId(Long roleId, TenantId tenantId) {
        long tenantValue = requireTenant(tenantId);
        List<Long> ids =
                roleScopeAuthCodeMapper
                        .selectListByQuery(
                                QueryWrapper.create()
                                        .eq(RoleScopeAuthCodeDO::getRoleId, roleId)
                                        .eq(RoleScopeAuthCodeDO::getTenantId, tenantValue)
                                        .eq(RoleScopeAuthCodeDO::getStatus, 1)
                                        .eq(RoleScopeAuthCodeDO::getDelFlag, 0))
                        .stream()
                        .map(RoleScopeAuthCodeDO::getAuthCodeId)
                        .toList();
        if (ids.isEmpty()) return List.of();
        return MapstructUtils.convert(
                authCodeMapper.selectListByQuery(
                        QueryWrapper.create()
                                .in(AuthCodeDO::getId, ids)
                                .eq(AuthCodeDO::getStatus, 1)
                                .eq(AuthCodeDO::getDelFlag, 0)),
                AuthCodeBO.class);
    }

    @Override
    public AuthCodeBO selectById(Long id) {
        return MapstructUtils.convert(authCodeMapper.selectOneById(id), AuthCodeBO.class);
    }

    @Override
    public AuthCodeBO insert(AuthCodeBO code) {
        AuthCodeDO data = MapstructUtils.convert(code, AuthCodeDO.class);
        authCodeMapper.insertSelective(data);
        return MapstructUtils.convert(data, AuthCodeBO.class);
    }

    @Override
    public void update(AuthCodeBO code) {
        authCodeMapper.update(MapstructUtils.convert(code, AuthCodeDO.class));
    }

    @Override
    public boolean existsByCode(String code, Long excludeId) {
        QueryWrapper query =
                QueryWrapper.create().eq(AuthCodeDO::getCode, code).eq(AuthCodeDO::getDelFlag, 0);
        if (excludeId != null) query.ne(AuthCodeDO::getId, excludeId);
        return authCodeMapper.selectCountByQuery(query) > 0;
    }

    @Override
    public boolean isAvailable(Long authCodeId, TenantId tenantId) {
        return tenantAuthCodeMapper.selectCountByQuery(
                        QueryWrapper.create()
                                .eq(TenantAuthCodeDO::getTenantId, requireTenant(tenantId))
                                .eq(TenantAuthCodeDO::getAuthCodeId, authCodeId)
                                .eq(TenantAuthCodeDO::getStatus, 1))
                > 0;
    }

    @Override
    public List<AuthCodeBO> selectAvailableByIds(List<Long> ids, TenantId tenantId) {
        long tenantValue = requireTenant(tenantId);
        if (ids == null || ids.isEmpty()) return List.of();
        List<Long> available =
                tenantAuthCodeMapper
                        .selectListByQuery(
                                QueryWrapper.create()
                                        .eq(TenantAuthCodeDO::getTenantId, tenantValue)
                                        .eq(TenantAuthCodeDO::getStatus, 1)
                                        .in(TenantAuthCodeDO::getAuthCodeId, ids))
                        .stream()
                        .map(TenantAuthCodeDO::getAuthCodeId)
                        .toList();
        if (available.isEmpty()) return List.of();
        return MapstructUtils.convert(
                authCodeMapper.selectListByQuery(
                        QueryWrapper.create()
                                .in(AuthCodeDO::getId, available)
                                .eq(AuthCodeDO::getStatus, 1)
                                .eq(AuthCodeDO::getDelFlag, 0)),
                AuthCodeBO.class);
    }

    @Override
    public boolean hasRoleAssignments(Long authCodeId) {
        return roleScopeAuthCodeMapper.selectCountByQuery(
                        QueryWrapper.create()
                                .eq(RoleScopeAuthCodeDO::getAuthCodeId, authCodeId)
                                .eq(RoleScopeAuthCodeDO::getDelFlag, 0))
                > 0;
    }

    @Override
    public void insertTenantCode(TenantAuthCodeBO assignment) {
        tenantAuthCodeMapper.insertSelective(
                MapstructUtils.convert(assignment, TenantAuthCodeDO.class));
    }

    @Override
    public void deleteTenantCode(TenantId tenantId, Long authCodeId) {
        tenantAuthCodeMapper.deleteByQuery(
                QueryWrapper.create()
                        .eq(TenantAuthCodeDO::getTenantId, requireTenant(tenantId))
                        .eq(TenantAuthCodeDO::getAuthCodeId, authCodeId));
    }

    @Override
    public long countActiveTenantLinks(Long authCodeId) {
        return tenantAuthCodeMapper.selectCountByQuery(
                QueryWrapper.create()
                        .eq(TenantAuthCodeDO::getAuthCodeId, authCodeId)
                        .eq(TenantAuthCodeDO::getStatus, 1));
    }

    @Override
    public void insertRoleAssignments(List<RoleScopeAuthCodeBO> assignments) {
        if (assignments == null || assignments.isEmpty()) return;
        roleScopeAuthCodeMapper.insertBatch(
                assignments.stream()
                        .map(item -> MapstructUtils.convert(item, RoleScopeAuthCodeDO.class))
                        .toList());
    }

    @Override
    public void deleteRoleAssignments(Long roleId, TenantId tenantId, Long authCodeId) {
        QueryWrapper query =
                QueryWrapper.create()
                        .eq(RoleScopeAuthCodeDO::getRoleId, roleId)
                        .eq(RoleScopeAuthCodeDO::getTenantId, requireTenant(tenantId));
        if (authCodeId != null) query.eq(RoleScopeAuthCodeDO::getAuthCodeId, authCodeId);
        roleScopeAuthCodeMapper.deleteByQuery(query);
    }

    private static long requireTenant(TenantId tenantId) {
        TenantId value = java.util.Objects.requireNonNull(tenantId, "tenantId must not be null");
        TenantScope.requireMatchesIfBound(value);
        return value.value();
    }
}
