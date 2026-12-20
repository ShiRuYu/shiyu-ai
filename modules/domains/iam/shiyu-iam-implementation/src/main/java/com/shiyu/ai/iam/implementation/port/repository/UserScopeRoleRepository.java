package com.shiyu.ai.iam.implementation.port.repository;

import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 用户-角色分配仓储：一条记录表示某用户在某租户下持有一个角色；
 * 按用户查询跨租户汇总其在各租户的分配，删除则精确限定到指定租户。
 */
public interface UserScopeRoleRepository {
    /**
     * 跨租户查询用户的全部角色分配（绕过当前租户过滤），
     * 未过滤分配的状态与删除标记，也无显式排序。
     *
     * @param userId 用户主键，必填且须为正数
     * @return 角色分配列表，含其在各租户下的分配；无分配时返回空列表
     */
    List<UserScopeRoleBO> selectByUserId(Long userId);

    /**
     * 批量查询多个用户的全部角色分配，跨租户汇总且不过滤状态与删除标记。
     *
     * @param userIds 用户主键集合；为 null 或空时返回空列表
     * @return 这些用户的角色分配列表；无匹配时返回空列表
     */
    default List<UserScopeRoleBO> selectByUserIds(List<Long> userIds) {
        return userIds == null
                ? List.of()
                : userIds.stream().flatMap(id -> selectByUserId(id).stream()).toList();
    }

    /**
     * 新增一条用户-角色分配；null 字段不写入，以便数据库默认值生效。
     *
     * @param userScopeRole 分配记录，含用户、角色及所属租户
     */
    void insert(UserScopeRoleBO userScopeRole);

    /**
     * 逻辑删除指定用户在指定租户下的全部角色分配（delFlag 置 1），
     * 仅影响 userId 与 tenantId 同时匹配的记录，其他租户下的分配不受影响。
     *
     * @param userId 被收回全部角色的用户主键
     * @param tenantId 分配所属租户，必填且须为正数、与已绑定的当前租户作用域一致
     */
    void deleteByUserIdAndTenantId(Long userId, TenantId tenantId);

    /**
     * 删除指定用户在指定租户下对指定角色的分配，仅影响三者同时匹配的记录。
     *
     * @param userId 被收回角色的用户主键
     * @param roleId 被收回的角色主键
     * @param tenantId 分配所属租户，须与已绑定的当前租户作用域一致
     */
    void deleteByUserIdRoleIdAndTenantId(Long userId, Long roleId, TenantId tenantId);
}
