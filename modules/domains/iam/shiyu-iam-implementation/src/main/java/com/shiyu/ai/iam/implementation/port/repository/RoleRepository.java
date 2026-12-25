package com.shiyu.ai.iam.implementation.port.repository;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;
import java.util.Map;

/**
 * 角色仓储：角色归属单一租户，并维护角色-菜单关联。
 * 各方法要求 tenantId 为正数且与已绑定的租户上下文一致；部分方法以跨租户方式读取，
 * 但仍以显式传入的 tenantId 等值过滤，不放宽租户范围。
 */
public interface RoleRepository {
    /**
     * 分页查询该租户未删除（delFlag=0）的角色，无显式排序。
     *
     * @param tenantId 租户标识，必填且须为正数
     * @param pageNo 分页页码，从 1 开始；为 null 时按 1 处理
     * @param pageSize 每页返回的数据数量；为 null 时按 10 处理
     * @param name 角色名称模糊匹配；为 null 或空时不加此条件
     * @return total 为符合条件的总数，items 为当前页列表（无数据时为空列表）
     */
    PageData<RoleBO> selectPage(
            TenantId tenantId, Number pageNo, Number pageSize, String name);

    /**
     * 查询该租户全部未删除（delFlag=0）的角色，无显式排序。
     *
     * @param tenantId 租户标识，必填且须为正数
     * @param status 角色状态（字符串形式，如 "1" 表示启用）；为 null 或空时不过滤状态
     * @return 角色列表；无匹配时返回空列表
     */
    List<RoleBO> selectAll(TenantId tenantId, String status);

    /**
     * 跨租户查询指定租户的全部角色（绕过当前租户过滤，但仍以 tenantId 等值限定），
     * 未过滤删除标记，也无显式排序。调用方须先校验目标租户在当前操作租户的可见范围内。
     *
     * @param status 角色状态（字符串形式，如 "1" 表示启用）；为 null 或空时不过滤状态
     * @param tenantId 目标租户标识，必填且须为正数
     * @return 角色列表；无匹配时返回空列表
     */
    List<RoleBO> selectAllByTenant(String status, TenantId tenantId);

    /**
     * 按主键在指定租户内查询角色（跨租户读取，但仍按 tenantId 等值过滤）；
     * 未过滤状态与删除标记。
     *
     * @param id 角色标识；为 null 时返回 null
     * @param tenantId 租户标识，必填且须为正数
     * @return 角色；不存在或不属于该租户时返回 null
     */
    RoleBO selectById(Long id, TenantId tenantId);

    /**
     * 插入角色（选择性插入）；code 为空时以 name 填充 code。
     *
     * @param roleBO 待插入的角色，tenantId 须为正数，否则抛 IllegalArgumentException
     * @return 入参对象本身，主键已回填到其 id
     */
    RoleBO insert(RoleBO roleBO);

    /**
     * 按 id 与 tenantId 更新未删除的角色一行（跨租户写入，仍限定在 roleBO.tenantId 内）。
     *
     * @param roleBO 待更新的角色；为 null、id 为 null 或 tenantId 非正数时返回 false
     * @return 更新到一行时返回 true，角色不存在、不属于该租户或已删除时返回 false
     */
    boolean update(RoleBO roleBO);

    /**
     * 物理删除角色及其在该租户下的关联：先删用户-角色、角色-菜单、角色-权限码关联，再删角色行。
     *
     * @param roleId 角色标识；为 null 时返回 false
     * @param tenantId 租户标识，必填且须为正数
     * @return 角色行被删除时返回 true；角色不存在或不属于该租户时返回 false（关联可能已被删除）
     */
    boolean deleteRoleAndRelations(Long roleId, TenantId tenantId);

    /**
     * 判断角色是否在当前租户范围内：属于 currentTenantId、启用（status=1）且未删除。
     *
     * @param roleId 角色标识；为 null 时返回 false
     * @param currentTenantId 当前租户标识，必填且须为正数
     * @return 角色在当前租户范围内时返回 true
     */
    boolean isRoleInScope(Long roleId, TenantId currentTenantId);

    /**
     * 判断角色是否归属指定租户且启用、未删除；以跨租户方式读取，
     * 不依赖当前租户上下文的过滤，但 tenantId 仍须与已绑定上下文一致。
     *
     * @param roleId 角色标识；为 null 时返回 false
     * @param tenantId 租户标识，必填且须为正数
     * @return 角色归属该租户时返回 true
     */
    boolean isRoleOwnedByTenant(Long roleId, TenantId tenantId);

    /**
     * 判断菜单是否全部在允许的租户范围内：每个菜单须启用、未删除，
     * 自身 tenantId 在 allowedTenantIds 内，且存在 allowedTenantIds 内租户的租户-菜单关联。
     *
     * @param menuIds 菜单标识列表；为 null 或空时返回 true，含 null 或重复标识时返回 false
     * @param allowedTenantIds 允许的租户标识列表；为 null 或空时返回 false
     * @return 全部菜单都在范围内时返回 true，任一不在或不存在时返回 false
     */
    boolean areMenusInTenantScope(List<Long> menuIds, List<Long> allowedTenantIds);

    /**
     * 批量查询多个角色在该租户下被授予的菜单标识，只计启用且未删除的菜单，
     * 每个角色的菜单按菜单 order、id 升序。
     *
     * @param tenantId 租户标识，必填且须为正数
     * @param roleIds 角色标识列表；为 null 或空时返回空 Map
     * @return 角色标识到菜单标识列表的映射；无菜单的角色不出现在键中
     */
    Map<Long, List<Long>> selectMenuIdsByRoleIds(TenantId tenantId, List<Long> roleIds);

    /**
     * 查询角色在该租户下被授予的菜单标识，只计启用且未删除的菜单，按菜单 order、id 升序。
     *
     * @param roleId 角色标识
     * @param roleTenantId 角色所属租户标识，必填；与 tenantId 不一致时返回空列表
     * @param tenantId 作用域租户标识，必填且须为正数
     * @return 菜单标识列表；角色无菜单或两租户不一致时返回空列表
     */
    List<Long> selectMenuIdsByRoleId(Long roleId, TenantId roleTenantId, TenantId tenantId);

    /**
     * 批量插入角色-菜单关联，关联的租户记为 tenantId；menuIds 为 null 或空时不做任何事。
     *
     * @param roleId 角色标识
     * @param roleTenantId 角色所属租户标识，必填；与 tenantId 不一致时抛 IllegalArgumentException
     * @param tenantId 作用域租户标识，必填且须为正数
     * @param menuIds 要授予的菜单标识列表
     */
    void insertRoleMenus(Long roleId, TenantId roleTenantId, TenantId tenantId, List<Long> menuIds);

    /**
     * 删除角色在该租户下的全部角色-菜单关联；
     * roleTenantId 与 tenantId 不一致时直接返回、不删除任何关联。
     *
     * @param roleId 角色标识
     * @param roleTenantId 角色所属租户标识，必填
     * @param tenantId 作用域租户标识，必填且须为正数
     */
    void deleteRoleMenus(Long roleId, TenantId roleTenantId, TenantId tenantId);
}
