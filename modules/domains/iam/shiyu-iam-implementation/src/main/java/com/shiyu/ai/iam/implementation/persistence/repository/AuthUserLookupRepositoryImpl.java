package com.shiyu.ai.iam.implementation.persistence.repository;

import com.mybatisflex.core.query.QueryWrapper;
import com.shiyu.ai.common.mybatis.tenant.TenantQueryExecutor;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.RoleDO;
import com.shiyu.ai.iam.implementation.persistence.dataobject.UserDO;
import com.shiyu.ai.iam.implementation.persistence.mapper.RoleMapper;
import com.shiyu.ai.iam.implementation.persistence.mapper.TenantMapper;
import com.shiyu.ai.iam.implementation.persistence.mapper.UserMapper;
import com.shiyu.ai.iam.implementation.persistence.mapper.UserScopeRoleMapper;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import jakarta.annotation.Resource;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * 鉴权侧用户查阅仓储实现：按 ID 查用户（含 extInfo 乐观更新）、查用户在各租户下的角色归属、
 * 按 ID/ID 集合查角色、查租户的超级角色与租户本身，供登录与会话恢复时组装身份信息。
 */
@Component
public class AuthUserLookupRepositoryImpl
        implements com.shiyu.ai.iam.implementation.port.repository.AuthUserLookupRepository {

    /**
     * 用户表 MyBatis 映射器。
     */
    @Resource private UserMapper userMapper;

    /**
     * 用户-角色范围关系表 MyBatis 映射器。
     */
    @Resource private UserScopeRoleMapper userScopeRoleMapper;

    /**
     * 角色表 MyBatis 映射器。
     */
    @Resource private RoleMapper roleMapper;

    /**
     * 租户表 MyBatis 映射器。
     */
    @Resource private TenantMapper tenantMapper;

    public UserBO selectUserById(Long userId) {
        return MapstructUtils.convert(userMapper.selectOneById(userId), UserBO.class);
    }

    public boolean updateUserExtInfo(Long userId, String extInfo) {
        if (userId == null) {
            return false;
        }
        UserDO user = new UserDO();
        user.setId(userId);
        user.setExtInfo(extInfo);
        return userMapper.update(user) > 0;
    }

    public List<UserScopeRoleBO> selectUserScopeRoles(Long userId) {
        // 登录上下文可能已经处于子租户，校验父租户超管身份时必须读取用户全部租户角色关系。
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(
                        () -> userScopeRoleMapper.selectByUserId(userId)),
                UserScopeRoleBO.class);
    }

    public RoleBO selectRoleById(Long roleId) {
        return MapstructUtils.convert(
                TenantQueryExecutor.readAcrossTenants(() -> roleMapper.selectOneById(roleId)),
                RoleBO.class);
    }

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

    /** 批量查询角色列表（按 ID 集合） */
    public List<RoleBO> selectRolesByIds(Set<Long> roleIds) {
        if (roleIds == null || roleIds.isEmpty()) {
            return List.of();
        }
        QueryWrapper qw = QueryWrapper.create().where(RoleDO::getId).in(roleIds);
        return MapstructUtils.convert(roleMapper.selectListByQuery(qw), RoleBO.class);
    }

    /** 根据ID查询租户（含 parentId 判断是否根租户） */
    public TenantBO selectTenantById(TenantId tenantId) {
        return MapstructUtils.convert(
                tenantMapper.selectOneById(requireTenant(tenantId)), TenantBO.class);
    }

    private static long requireTenant(TenantId tenantId) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is required for auth lookup");
        }
        TenantScope.requireMatchesIfBound(tenantId);
        return tenantId.value();
    }
}
