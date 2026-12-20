package com.shiyu.ai.iam.implementation.port.repository;

import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import java.util.List;

/**
 * 鉴权只读仓储：沿用户-角色-权限码链路加载权限码字符串。
 * 各查询只计启用（status=1）且未删除（delFlag=0）的角色、关联与权限码，并限定在指定租户内；
 * tenantId 必填且须为正数、与已绑定的租户上下文一致。
 */
public interface AuthRepository {
    /**
     * 查询用户在该租户下持有的角色编码：只计启用（status=1）且未删除（delFlag=0）
     * 的角色分配与角色，去重后按角色 id 升序返回。
     *
     * @param userId 用户标识，必填
     * @param tenantId 租户标识，必填
     * @return 角色编码列表；用户在该租户无有效角色时返回空列表
     */
    List<String> selectRoleCodesByUserId(UserId userId, TenantId tenantId);

    /**
     * 查询用户在该租户下以指定角色持有的权限码，去重后按权限码 id 升序返回。
     *
     * @param userId 用户标识，必填
     * @param tenantId 租户标识，必填
     * @param roleCode 角色编码，必填且不能为空白
     * @return 权限码字符串列表；用户未持有该角色或角色无权限码时返回空列表
     */
    List<String> selectCodesByUserIdAndRoleCode(UserId userId, TenantId tenantId, String roleCode);

    /**
     * 按角色编码查询该租户角色被授予的权限码并去重，不校验任何用户是否持有该角色。
     *
     * @param roleCode 角色编码，必填且不能为空白
     * @param tenantId 租户标识，必填
     * @return 权限码字符串列表；角色不存在或无权限码时返回空列表
     */
    List<String> selectCodesByRoleCodeAndTenant(String roleCode, TenantId tenantId);

    /**
     * 按用户名查询其在该租户下全部角色汇总的权限码，去重后按权限码 id 升序返回；
     * 用户本身也须启用且未删除。
     *
     * @param username 用户名，精确匹配
     * @param tenantId 租户标识，必填
     * @return 权限码字符串列表；用户不存在或无权限码时返回空列表
     */
    List<String> selectCodesByUsername(String username, TenantId tenantId);

    /**
     * 查询用户在当前租户下全部角色汇总的权限码，去重后按权限码 id 升序返回。
     *
     * @param userId 用户标识，必填
     * @param currentTenantId 当前租户标识，必填，权限码只按此租户过滤
     * @return 权限码字符串列表；用户在该租户无角色或无权限码时返回空列表
     */
    List<String> selectCodesByUserId(UserId userId, TenantId currentTenantId);

    /**
     * 查询指定角色在该租户下被授予的权限码，按权限码 id 升序返回；本方法不去重，
     * 重复的角色-权限码关联会产生重复的权限码。
     *
     * @param roleId 角色标识
     * @param tenantId 租户标识，必填
     * @return 权限码字符串列表；角色不存在或无权限码时返回空列表
     */
    List<String> selectCodesByRoleId(Long roleId, TenantId tenantId);
}
