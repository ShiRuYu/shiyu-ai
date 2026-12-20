package com.shiyu.ai.iam.implementation.persistence.repository;

import static com.mybatisflex.core.query.QueryMethods.column;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.iam.implementation.persistence.dataobject.AuthCodeDO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.RoleDO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.RoleScopeAuthCodeDO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.UserDO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.UserScopeRoleDO;
import com.shiyu.ai.iam.implementation.persistence.mapper.AuthCodeMapper;
import com.shiyu.ai.iam.implementation.persistence.mapper.RoleMapper;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;
import com.shiyu.ai.kernel.context.UserId;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 鉴权查询仓储实现：只读地解析角色与权限码——按用户在当前租户下的角色归属查角色编码，
 * 并沿用户-角色→角色-权限码联表查用户/用户名/角色编码/角色 ID 对应的权限码集合，
 * 全程只取 status=1 且 delFlag=0 的角色、关系与权限码，供 SaToken 鉴权使用。
 */
@Component
public class AuthRepositoryImpl
        implements com.shiyu.ai.iam.implementation.port.repository.AuthRepository {

    /**
     * 权限码表 MyBatis 映射器。
     */
    @Resource private AuthCodeMapper authCodeMapper;

    /**
     * 角色表 MyBatis 映射器。
     */
    @Resource private RoleMapper roleMapper;

    /**
     * 根据用户 ID + 当前租户查询角色编码列表
     *
     * <p>JOIN: auth_user_scope_role → auth_role
     *
     * @param userId 用户ID
     * @param tenantId 当前租户ID
     * @return 角色编码列表
     */
    public List<String> selectRoleCodesByUserId(UserId userId, TenantId tenantId) {
        long tenantValue = requireTenant(tenantId);
        long userValue = requireUser(userId);
        QueryWrapper qw =
                QueryWrapper.create()
                        .select(column(RoleDO::getCode))
                        .from(RoleDO.class)
                        .innerJoin(UserScopeRoleDO.class)
                        .on(column(RoleDO::getId).eq(column(UserScopeRoleDO::getRoleId)))
                        .where(UserScopeRoleDO::getUserId)
                        .eq(userValue)
                        .and(column(UserScopeRoleDO::getTenantId).eq(tenantValue))
                        .and(RoleDO::getTenantId)
                        .eq(tenantValue)
                        .and(RoleDO::getStatus)
                        .eq(1)
                        .and(RoleDO::getDelFlag)
                        .eq(0)
                        .and(UserScopeRoleDO::getStatus)
                        .eq(1)
                        .and(UserScopeRoleDO::getDelFlag)
                        .eq(0);
        qw.orderBy(RoleDO::getId);
        List<RoleDO> list = roleMapper.selectListByQuery(qw);
        return list.stream().map(RoleDO::getCode).distinct().collect(Collectors.toList());
    }

    /**
     * 根据用户 ID + 当前租户 + 角色编码查询权限码列表
     *
     * <p>JOIN: auth_user_scope_role → auth_role → auth_role_scope_auth_code → auth_auth_code
     *
     * <p>仅返回用户在指定租户下、指定角色的权限码，避免跨角色越权。
     *
     * @param userId 用户ID
     * @param tenantId 当前租户ID
     * @param roleCode 当前角色编码
     * @return 权限码列表
     */
    public List<String> selectCodesByUserIdAndRoleCode(
            UserId userId, TenantId tenantId, String roleCode) {
        long tenantValue = requireTenant(tenantId);
        long userValue = requireUser(userId);
        requireRoleCode(roleCode);
        QueryWrapper qw =
                QueryWrapper.create()
                        .select(column(AuthCodeDO::getCode))
                        .from(AuthCodeDO.class)
                        .innerJoin(RoleScopeAuthCodeDO.class)
                        .on(
                                column(AuthCodeDO::getId)
                                        .eq(column(RoleScopeAuthCodeDO::getAuthCodeId)))
                        .innerJoin(RoleDO.class)
                        .on(column(RoleScopeAuthCodeDO::getRoleId).eq(column(RoleDO::getId)))
                        .innerJoin(UserScopeRoleDO.class)
                        .on(column(RoleDO::getId).eq(column(UserScopeRoleDO::getRoleId)))
                        .where(UserScopeRoleDO::getUserId)
                        .eq(userValue)
                        .and(RoleDO::getCode)
                        .eq(roleCode)
                        .and(RoleDO::getTenantId)
                        .eq(tenantValue)
                        .and(
                                column(RoleScopeAuthCodeDO::getTenantId)
                                        .eq(column(UserScopeRoleDO::getTenantId)))
                        .and(column(UserScopeRoleDO::getTenantId).eq(tenantValue))
                        .and(AuthCodeDO::getStatus)
                        .eq(1)
                        .and(AuthCodeDO::getDelFlag)
                        .eq(0)
                        .and(RoleScopeAuthCodeDO::getStatus)
                        .eq(1)
                        .and(RoleScopeAuthCodeDO::getDelFlag)
                        .eq(0)
                        .and(RoleDO::getStatus)
                        .eq(1)
                        .and(RoleDO::getDelFlag)
                        .eq(0)
                        .and(UserScopeRoleDO::getStatus)
                        .eq(1)
                        .and(UserScopeRoleDO::getDelFlag)
                        .eq(0);
        qw.orderBy(AuthCodeDO::getId);
        List<AuthCodeDO> list = authCodeMapper.selectListByQuery(qw);
        return list.stream().map(AuthCodeDO::getCode).distinct().collect(Collectors.toList());
    }

    /** 父租户超级管理员切换到子租户时，按目标租户超级角色计算权限。 */
    public List<String> selectCodesByRoleCodeAndTenant(String roleCode, TenantId tenantId) {
        long tenantValue = requireTenant(tenantId);
        requireRoleCode(roleCode);
        QueryWrapper qw =
                QueryWrapper.create()
                        .select(column(AuthCodeDO::getCode))
                        .from(AuthCodeDO.class)
                        .innerJoin(RoleScopeAuthCodeDO.class)
                        .on(
                                column(AuthCodeDO::getId)
                                        .eq(column(RoleScopeAuthCodeDO::getAuthCodeId)))
                        .innerJoin(RoleDO.class)
                        .on(column(RoleScopeAuthCodeDO::getRoleId).eq(column(RoleDO::getId)))
                        .where(RoleDO::getCode)
                        .eq(roleCode)
                        .and(RoleDO::getTenantId)
                        .eq(tenantValue)
                        .and(RoleScopeAuthCodeDO::getTenantId)
                        .eq(tenantValue)
                        .and(AuthCodeDO::getStatus)
                        .eq(1)
                        .and(AuthCodeDO::getDelFlag)
                        .eq(0)
                        .and(RoleScopeAuthCodeDO::getStatus)
                        .eq(1)
                        .and(RoleScopeAuthCodeDO::getDelFlag)
                        .eq(0)
                        .and(RoleDO::getStatus)
                        .eq(1)
                        .and(RoleDO::getDelFlag)
                        .eq(0);
        return authCodeMapper.selectListByQuery(qw).stream()
                .map(AuthCodeDO::getCode)
                .distinct()
                .toList();
    }

    /**
     * 解析编码by用户名。
     *
     * <p>JOIN: auth_user → auth_user_scope_role → auth_role_scope_auth_code → auth_auth_code
     */
    public List<String> selectCodesByUsername(String username, TenantId tenantId) {
        long tenantValue = requireTenant(tenantId);
        QueryWrapper qw =
                QueryWrapper.create()
                        .select(column(AuthCodeDO::getCode))
                        .from(AuthCodeDO.class)
                        .innerJoin(RoleScopeAuthCodeDO.class)
                        .on(
                                column(AuthCodeDO::getId)
                                        .eq(column(RoleScopeAuthCodeDO::getAuthCodeId)))
                        .innerJoin(RoleDO.class)
                        .on(column(RoleScopeAuthCodeDO::getRoleId).eq(column(RoleDO::getId)))
                        .innerJoin(UserScopeRoleDO.class)
                        .on(
                                column(RoleScopeAuthCodeDO::getRoleId)
                                        .eq(column(UserScopeRoleDO::getRoleId)))
                        .innerJoin(UserDO.class)
                        .on(column(UserScopeRoleDO::getUserId).eq(column(UserDO::getId)))
                        .where(UserDO::getUsername)
                        .eq(username)
                        .and(
                                column(RoleScopeAuthCodeDO::getTenantId)
                                        .eq(column(UserScopeRoleDO::getTenantId)))
                        .and(column(UserScopeRoleDO::getTenantId).eq(tenantValue))
                        .and(RoleDO::getTenantId)
                        .eq(tenantValue)
                        .and(RoleDO::getStatus)
                        .eq(1)
                        .and(RoleDO::getDelFlag)
                        .eq(0)
                        .and(AuthCodeDO::getStatus)
                        .eq(1)
                        .and(AuthCodeDO::getDelFlag)
                        .eq(0)
                        .and(RoleScopeAuthCodeDO::getStatus)
                        .eq(1)
                        .and(RoleScopeAuthCodeDO::getDelFlag)
                        .eq(0)
                        .and(UserScopeRoleDO::getStatus)
                        .eq(1)
                        .and(UserScopeRoleDO::getDelFlag)
                        .eq(0)
                        .and(UserDO::getStatus)
                        .eq(1)
                        .and(UserDO::getDelFlag)
                        .eq(0);
        qw.orderBy(AuthCodeDO::getId);
        List<AuthCodeDO> list = authCodeMapper.selectListByQuery(qw);
        return list.stream().map(AuthCodeDO::getCode).distinct().collect(Collectors.toList());
    }

    /**
     * 解析编码by用户标识。
     *
     * <p>JOIN: auth_user_scope_role → auth_role_scope_auth_code → auth_auth_code
     *
     * @param userId 用户ID
     * @param currentTenantId 当前切换租户 ID（必填）
     */
    public List<String> selectCodesByUserId(UserId userId, TenantId currentTenantId) {
        long tenantValue = requireTenant(currentTenantId);
        long userValue = requireUser(userId);
        QueryWrapper qw =
                QueryWrapper.create()
                        .select(column(AuthCodeDO::getCode))
                        .from(AuthCodeDO.class)
                        .innerJoin(RoleScopeAuthCodeDO.class)
                        .on(
                                column(AuthCodeDO::getId)
                                        .eq(column(RoleScopeAuthCodeDO::getAuthCodeId)))
                        .innerJoin(UserScopeRoleDO.class)
                        .on(
                                column(RoleScopeAuthCodeDO::getRoleId)
                                        .eq(column(UserScopeRoleDO::getRoleId)))
                        .innerJoin(RoleDO.class)
                        .on(column(RoleScopeAuthCodeDO::getRoleId).eq(column(RoleDO::getId)))
                        .where(UserScopeRoleDO::getUserId)
                        .eq(userValue)
                        .and(
                                column(RoleScopeAuthCodeDO::getTenantId)
                                        .eq(column(UserScopeRoleDO::getTenantId)))
                        .and(RoleDO::getTenantId)
                        .eq(tenantValue)
                        .and(RoleDO::getStatus)
                        .eq(1)
                        .and(RoleDO::getDelFlag)
                        .eq(0)
                        .and(AuthCodeDO::getStatus)
                        .eq(1)
                        .and(AuthCodeDO::getDelFlag)
                        .eq(0)
                        .and(RoleScopeAuthCodeDO::getStatus)
                        .eq(1)
                        .and(RoleScopeAuthCodeDO::getDelFlag)
                        .eq(0)
                        .and(UserScopeRoleDO::getStatus)
                        .eq(1)
                        .and(UserScopeRoleDO::getDelFlag)
                        .eq(0);
        // 按当前租户过滤权限码，避免跨租户越权
        qw.and(RoleScopeAuthCodeDO::getTenantId).eq(tenantValue);
        qw.orderBy(AuthCodeDO::getId);
        List<AuthCodeDO> list = authCodeMapper.selectListByQuery(qw);
        return list.stream().map(AuthCodeDO::getCode).distinct().collect(Collectors.toList());
    }

    /** 根据角色ID查询权限码列表 */
    public List<String> selectCodesByRoleId(Long roleId, TenantId tenantId) {
        long tenantValue = requireTenant(tenantId);
        QueryWrapper qw =
                QueryWrapper.create()
                        .select(column(AuthCodeDO::getCode))
                        .from(AuthCodeDO.class)
                        .innerJoin(RoleScopeAuthCodeDO.class)
                        .on(
                                column(AuthCodeDO::getId)
                                        .eq(column(RoleScopeAuthCodeDO::getAuthCodeId)))
                        .innerJoin(RoleDO.class)
                        .on(column(RoleScopeAuthCodeDO::getRoleId).eq(column(RoleDO::getId)))
                        .where(RoleScopeAuthCodeDO::getRoleId)
                        .eq(roleId)
                        .and(RoleScopeAuthCodeDO::getTenantId)
                        .eq(tenantValue)
                        .and(RoleDO::getTenantId)
                        .eq(tenantValue)
                        .and(AuthCodeDO::getStatus)
                        .eq(1)
                        .and(AuthCodeDO::getDelFlag)
                        .eq(0)
                        .and(RoleScopeAuthCodeDO::getStatus)
                        .eq(1)
                        .and(RoleScopeAuthCodeDO::getDelFlag)
                        .eq(0)
                        .and(RoleDO::getStatus)
                        .eq(1)
                        .and(RoleDO::getDelFlag)
                        .eq(0);
        qw.orderBy(AuthCodeDO::getId);
        List<AuthCodeDO> list = authCodeMapper.selectListByQuery(qw);
        return list.stream().map(AuthCodeDO::getCode).collect(Collectors.toList());
    }

    private static long requireTenant(TenantId tenantId) {
        TenantId value = java.util.Objects.requireNonNull(tenantId, "tenantId must not be null");
        if (value.value() <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        TenantScope.requireMatchesIfBound(value);
        return value.value();
    }

    private static long requireUser(UserId userId) {
        return java.util.Objects.requireNonNull(userId, "userId must not be null").value();
    }

    private static String requireRoleCode(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            throw new IllegalArgumentException("roleCode must not be blank");
        }
        return roleCode;
    }
}
