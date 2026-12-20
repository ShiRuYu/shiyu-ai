package com.shiyu.ai.iam.implementation.port.repository;

import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;
import java.util.Set;

/**
 * 鉴权与登录上下文用的查找仓储：按标识读取用户、角色与租户，并更新用户扩展信息。
 * 其中角色按 id 查询、租户超管角色查询为跨租户读取（绕过当前租户过滤），调用方须自行做权限判断。
 */
public interface AuthUserLookupRepository {
    /**
     * 按主键查询用户，不做租户、状态或删除标记过滤。
     *
     * @param userId 用户标识
     * @return 用户；不存在时返回 null
     */
    UserBO selectUserById(Long userId);

    /**
     * 只更新指定用户的 extInfo 字段，其余字段不动。
     *
     * @param userId 用户标识；为 null 时直接返回 false
     * @param extInfo 新的扩展信息内容
     * @return 更新到一行时返回 true，用户不存在时返回 false
     */
    boolean updateUserExtInfo(Long userId, String extInfo);

    /**
     * 跨租户查询用户的全部角色分配（绕过当前租户过滤），供校验父租户超管身份等场景使用；
     * 未过滤分配的状态与删除标记，也无显式排序。
     *
     * @param userId 用户标识
     * @return 角色分配列表，含其在各租户下的分配；无分配时返回空列表
     */
    List<UserScopeRoleBO> selectUserScopeRoles(Long userId);

    /**
     * 跨租户按主键查询角色，不做状态或删除标记过滤，
     * 用于登录上下文已在子租户时校验父租户角色等场景。
     *
     * @param roleId 角色标识
     * @return 角色；不存在时返回 null
     */
    RoleBO selectRoleById(Long roleId);

    /**
     * 跨租户查询该租户的超管角色：角色编码为 tenant_super 或 super、启用且未删除，
     * 按 id 升序取第一条。
     *
     * @param tenantId 租户标识，必填且须与已绑定的租户上下文一致
     * @return 超管角色；该租户未配置时返回 null
     */
    RoleBO selectTenantSuperRole(TenantId tenantId);

    /**
     * 按标识集合批量查询角色，未显式过滤状态与删除标记。
     *
     * @param roleIds 角色标识集合；为 null 或空时返回空列表
     * @return 查到的角色列表，不存在的标识不出现在结果中
     */
    List<RoleBO> selectRolesByIds(Set<Long> roleIds);

    /**
     * 按主键查询租户。
     *
     * @param tenantId 租户标识，必填且须与已绑定的租户上下文一致
     * @return 租户；不存在时返回 null
     */
    TenantBO selectTenantById(TenantId tenantId);
}
