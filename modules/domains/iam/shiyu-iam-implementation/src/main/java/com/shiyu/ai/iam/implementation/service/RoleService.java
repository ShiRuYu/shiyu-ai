package com.shiyu.ai.iam.implementation.service;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.iam.implementation.request.RoleRequest;
import com.shiyu.ai.iam.implementation.vo.RoleVO;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 角色服务：角色查询与增删改，以及角色-菜单、用户-角色两类授权关系的维护。
 * 跨租户操作仅限平台管理员或父租户超级管理员，且目标须为当前租户后代中的启用租户；
 * 授权变更后清路由菜单缓存。
 */
public interface RoleService {
    /**
     * 列出指定租户的全部角色。tenantId 为 null 或不在 actor 可管理范围
     * （本租户，或平台管理员/父租户超级管理员可见的后代启用租户）时返回空列表。
     *
     * @param actor 操作者上下文，决定可管理的租户范围
     * @param status 角色状态筛选条件，空表示不按状态过滤
     * @param tenantId 目标租户，只返回归属该租户的角色
     * @return 角色列表，范围不合法时为空列表
     */
    List<RoleVO> allRolesView(ActorContext actor, String status, TenantId tenantId);

    /**
     * 查询角色详情并填充其已授权的菜单 id 列表（permissions）。
     * 租户不在 actor 可管理范围、角色不归属该租户、或角色未启用/已删除时返回 null。
     *
     * @param actor 操作者上下文，决定可管理的租户范围
     * @param id 角色 id
     * @param tenantId 角色所属租户
     * @return 角色详情，不可见或不存在时返回 null
     */
    RoleVO detailView(ActorContext actor, Long id, TenantId tenantId);

    /**
     * 在 request 指定且 actor 可管理的租户内新建角色（事务内完成），并写入其菜单授权，
     * 成功后清全部路由菜单缓存。归属租户必填，须为本租户，或平台管理员/父租户超级管理员
     * 可见的后代启用租户；菜单 id 非空时须全部在 actor 当前租户可见范围内，否则抛错。
     *
     * @param actor 操作者上下文，决定可管理的租户与菜单范围
     * @param request 角色编码、名称、归属租户、状态与菜单 id 列表（permissions）
     * @return 是否创建成功；缺归属租户或目标租户不在可管理范围时返回 false
     */
    boolean createRole(ActorContext actor, RoleRequest request);

    /**
     * 更新角色基本信息（事务内完成）：角色须在 actor 当前租户内，request 的归属租户须可管理
     * 且与原归属一致，不允许迁移租户。菜单 id 为 null 时不动授权，非 null 时全量替换
     * （先删后插，空列表表示清空），且须全部在 actor 当前租户可见范围内，否则抛错；
     * 成功后清全部路由菜单缓存。
     *
     * @param actor 操作者上下文，决定可管理的租户与菜单范围
     * @param id 目标角色 id
     * @param request 更新后的角色编码、名称、归属租户、状态与菜单 id 列表（permissions）
     * @return 是否更新成功；缺归属租户、角色不在当前租户内、或租户不一致/不可管理时返回 false
     */
    boolean updateRole(ActorContext actor, Long id, RoleRequest request);

    /**
     * 分页查询 actor 当前租户的角色并批量填充每行已授权的菜单 id 列表。
     *
     * @param actor 操作者上下文，取其当前租户
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @param name 角色名称筛选条件，空表示不按名称过滤
     * @return 当前页角色与筛选后总数
     */
    PageData<RoleVO> getRoleList(ActorContext actor, Number pageNum, Number pageSize, String name);

    /**
     * 把角色的菜单授权全量替换为给定菜单集合（去重，先删后插，事务内完成），
     * menuIds 为 null 或空表示清空授权；成功后清全部路由菜单缓存。
     * 角色不归属 tenantId、租户不在 actor 可管理范围、或任一菜单不在当前租户可见范围时
     * 返回 false 且不改动原授权。
     *
     * @param actor 操作者上下文，决定可管理的租户与菜单范围
     * @param id 目标角色 id
     * @param tenantId 角色所属租户
     * @param menuIds 目标菜单 id 列表
     * @return 是否替换成功
     */
    boolean replaceRoleMenus(ActorContext actor, Long id, TenantId tenantId, List<Long> menuIds);

    /**
     * 删除 actor 当前租户作用域内的角色及其关联关系（事务内完成），成功后清全部路由菜单缓存。
     *
     * @param actor 操作者上下文，取其当前租户作为删除范围
     * @param id 目标角色 id
     * @return 是否删除成功；角色不在当前租户作用域内时返回 false
     */
    boolean deleteRole(ActorContext actor, Long id);

    /**
     * 把指定用户从该角色在 tenantId 下的分配中移除，逐个清其路由菜单缓存；
     * userIds 为空直接返回 true。角色不归属 tenantId、租户不在 actor 可管理范围、
     * 或任一用户不在 actor 作用域内时返回 false 且不移除任何人。
     *
     * @param actor 操作者上下文，决定可管理的租户与用户范围
     * @param id 目标角色 id
     * @param tenantId 分配所属租户
     * @param userIds 待移除的用户 id 列表
     * @return 是否移除成功
     */
    boolean removeUserRoles(ActorContext actor, Long id, TenantId tenantId, List<Long> userIds);

    /**
     * 把该角色在 tenantId 下分配给指定用户，逐个清其路由菜单缓存；
     * userIds 为空直接返回 true。角色不归属 tenantId、租户不在 actor 可管理范围、
     * 或任一用户不在 actor 作用域内时返回 false 且不分配任何人。
     *
     * @param actor 操作者上下文，决定可管理的租户与用户范围
     * @param id 目标角色 id
     * @param tenantId 分配所属租户
     * @param userIds 待分配的用户 id 列表
     * @return 是否分配成功
     */
    boolean assignUserRoles(ActorContext actor, Long id, TenantId tenantId, List<Long> userIds);
}
