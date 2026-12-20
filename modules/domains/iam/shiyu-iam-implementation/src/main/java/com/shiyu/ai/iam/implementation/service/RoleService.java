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
     * 创建并保存业务对象。
     *
     * @param actor 当前操作主体上下文。
     * @param request 请求参数。
     *
     * @return 条件是否满足。
     */
    boolean createRole(ActorContext actor, RoleRequest request);

    /**
     * 更新业务对象及其关联数据。
     *
     * @param actor 当前操作主体上下文。
     * @param id 目标对象标识。
     * @param request 请求参数。
     *
     * @return 条件是否满足。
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
     * 删除指定业务对象或关联数据。
     *
     * @param actor 当前操作主体上下文。
     * @param id 目标对象标识。
     *
     * @return 条件是否满足。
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
