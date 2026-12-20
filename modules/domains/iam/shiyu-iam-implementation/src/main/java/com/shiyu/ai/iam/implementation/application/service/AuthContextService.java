package com.shiyu.ai.iam.implementation.application.service;

import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.iam.implementation.api.response.AuthRoleResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthScopeRoleResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthTenantResponse;
import com.shiyu.ai.iam.implementation.api.response.AuthUserResponse;
import com.shiyu.ai.iam.implementation.port.repository.AuthUserLookupRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRepository;
import com.shiyu.ai.kernel.context.TenantId;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 认证上下文的只读查询服务：按标识查用户、租户、角色、租户超级
 * 管理员角色、用户的作用域角色分配与租户后代范围，转换为接口响应
 * 对象供上层组装登录上下文。不做权限判定，调用方负责访问控制。
 */
@Service
@RequiredArgsConstructor
public class AuthContextService {
    /**
     * 用户查询仓储，按账号/标识定位用户（含跨租户查找）。
     */
    private final AuthUserLookupRepository userLookup;
    /**
     * 租户仓储，查租户及其菜单/权限码授权。
     */
    private final TenantRepository tenantRepository;

    /**
     * 按用户标识查询用户并转换为响应对象。
     *
     * @param id 用户标识
     * @return 用户响应对象；用户不存在时为仓储查询结果转换后的空值
     */
    public AuthUserResponse user(Long id) {
        return MapstructUtils.convert(userLookup.selectUserById(id), AuthUserResponse.class);
    }

    /**
     * 按租户标识查询租户并转换为响应对象。
     *
     * @param id 租户标识，可为 {@code null}
     * @return 租户响应对象；id 为 {@code null} 时直接返回 {@code null}
     */
    public AuthTenantResponse tenant(Long id) {
        return id == null
                ? null
                : MapstructUtils.convert(
                        userLookup.selectTenantById(new TenantId(id)), AuthTenantResponse.class);
    }

    /**
     * 按角色标识查询角色并转换为响应对象。
     *
     * @param id 角色标识
     * @return 角色响应对象；角色不存在时为仓储查询结果转换后的空值
     */
    public AuthRoleResponse role(Long id) {
        return MapstructUtils.convert(userLookup.selectRoleById(id), AuthRoleResponse.class);
    }

    /**
     * 查询指定租户的超级管理员角色并转换为响应对象。
     *
     * @param tenantId 租户标识，不能为 {@code null}
     * @return 超级管理员角色响应对象；租户未配置时为查询结果转换后的空值
     */
    public AuthRoleResponse tenantSuperRole(TenantId tenantId) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is required");
        }
        return MapstructUtils.convert(
                userLookup.selectTenantSuperRole(tenantId), AuthRoleResponse.class);
    }

    /**
     * 查询用户在各租户下的作用域角色分配并转换为响应列表。
     *
     * @param userId 用户标识
     * @return 作用域角色分配响应列表，无分配时为空集合
     */
    public List<AuthScopeRoleResponse> scopeRoles(Long userId) {
        return MapstructUtils.convert(
                userLookup.selectUserScopeRoles(userId), AuthScopeRoleResponse.class);
    }

    /**
     * 查询租户子树范围内的全部租户标识（含该租户自身与所有后代），
     * 供上层做租户数据范围过滤。
     *
     * @param tenantId 子树根租户标识，不能为 {@code null}
     * @return 根租户及后代租户的标识列表
     */
    public List<Long> descendantTenantIds(TenantId tenantId) {
        if (tenantId == null) {
            throw new IllegalArgumentException("tenantId is required");
        }
        return tenantRepository.selectDescendantIds(tenantId);
    }
}
