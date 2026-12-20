package com.shiyu.ai.iam.implementation.service;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.iam.implementation.api.request.AuthCodeRequest;
import com.shiyu.ai.iam.implementation.api.response.AuthCodeResponse;
import com.shiyu.ai.iam.implementation.request.AuthCodePageRequest;
import com.shiyu.ai.iam.implementation.vo.AuthCodeOptionVO;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;

import java.util.List;

/**
 * 权限码（auth code）目录与角色授权服务：维护当前租户可用的权限码，
 * 并增删角色在指定租户作用域下被授予的权限码。菜单与角色本身的增删不在此服务内；
 * 所有方法要求 actor 非空，租户范围以 actor 当前租户为根。
 */
public interface AuthCodeService {
    /**
     * 列出 actor 当前租户可用的全部权限码（与 {@link #options(ActorContext)} 同一目录口径），
     * 编码按冒号拆出 module / resource / action 三段。
     *
     * @param actor 操作者上下文，取其当前租户
     *
     * @return 当前租户权限码选项列表，无可用权限码时为空列表
     */
    List<AuthCodeOptionVO> list(ActorContext actor);

    /**
     * 查询角色在指定租户作用域下已被授予的权限码字符串（去重）。
     * 校验：角色须归属 tenantId，tenantId 须为启用租户且在 actor 当前租户或其后代范围内，
     * 不满足抛 IllegalArgumentException。
     *
     * @param actor 操作者上下文，决定可管理的租户范围
     * @param roleId 目标角色 id
     * @param tenantId 授权所属租户
     * @return 去重后的权限码字符串列表，未授权时为空列表
     */
    List<String> listRoleAuthCodes(ActorContext actor, Long roleId, TenantId tenantId);

    /**
     * 列出 actor 当前租户可用的全部权限码选项，供授权界面勾选；
     * 编码按冒号拆出 module / resource / action 三段。
     *
     * @param actor 操作者上下文，取其当前租户
     * @return 当前租户权限码选项列表
     */
    List<AuthCodeOptionVO> options(ActorContext actor);

    /**
     * 新建权限码并挂到 actor 当前租户下（状态置为启用，事务内完成）。
     * 编码必填、长度不超过 64 且全局唯一，重复或不合法抛 IllegalArgumentException。
     *
     * @param actor 操作者上下文，新权限码归属其当前租户
     * @param request 权限码编码（code）与名称（name）
     * @return 新建权限码的 id、编码与名称
     */
    AuthCodeResponse create(ActorContext actor, AuthCodeRequest request);

    /**
     * 更新 actor 当前租户可用权限码的编码与名称，保留原状态、删除标记与创建时间，
     * 只刷新更新时间。编码必填、长度不超过 64 且全局唯一（排除自身），不合法或
     * 与他人重复抛 IllegalArgumentException；权限码不存在或当前租户不可用时返回 false。
     *
     * @param actor 操作者上下文，限定可更新的租户范围
     * @param id 待更新权限码 id
     * @param request 更新后的权限码编码（code）与名称（name）
     *
     * @return 是否更新成功
     */
    boolean update(ActorContext actor, Long id, AuthCodeRequest request);

    /**
     * 解除权限码与 actor 当前租户的可用绑定（事务内完成）；解除后已无任何租户
     * 有效绑定时，再逻辑删除权限码本体。仍分配给角色时抛 IllegalStateException，
     * 须先取消授权；权限码不存在或当前租户不可用时返回 false。
     *
     * @param actor 操作者上下文，决定解除绑定的租户
     * @param id 待删除权限码 id
     *
     * @return 是否删除成功
     */
    boolean delete(ActorContext actor, Long id);

    /**
     * 给角色增量授予权限码，已有授权保留、重复 id 去重跳过（事务内完成）。
     * 作用域无效（角色不归属 tenantId，或 tenantId 非启用租户/不在 actor 当前租户及其后代内）、
     * authCodeIds 为空、或任一 id 不是该租户可用权限码时返回 false 且不写入。
     *
     * @param actor 操作者上下文，决定可管理的租户范围
     * @param roleId 目标角色 id
     * @param tenantId 授权所属租户
     * @param authCodeIds 待授予的权限码 id 列表
     * @return 是否授予成功
     */
    boolean grant(ActorContext actor, Long roleId, TenantId tenantId, List<Long> authCodeIds);

    /**
     * 把角色在 tenantId 下的权限码全量替换为给定编码集合（先删后插，事务内完成）；
     * authCodes 为 null 或空表示清空该角色在此租户下的全部授权。
     * 作用域无效、或任一编码不在该租户可用目录内时返回 false 且不改动原授权。
     *
     * @param actor 操作者上下文，决定可管理的租户范围
     * @param roleId 目标角色 id
     * @param tenantId 授权所属租户
     * @param authCodes 目标权限码字符串列表（去空白、去重后校验）
     * @return 是否替换成功
     */
    boolean replace(ActorContext actor, Long roleId, TenantId tenantId, List<String> authCodes);

    /**
     * 撤销角色在 tenantId 下对单个权限码的授权；未曾授予时删除无效果仍返回 true。
     * 作用域无效（角色不归属 tenantId，或 tenantId 非启用租户/不在 actor 当前租户及其后代内）返回 false。
     *
     * @param actor 操作者上下文，决定可管理的租户范围
     * @param roleId 目标角色 id
     * @param tenantId 授权所属租户
     * @param authCodeId 待撤销的权限码 id
     * @return 是否撤销成功
     */
    boolean revoke(ActorContext actor, Long roleId, TenantId tenantId, Long authCodeId);

    /**
     * 在 actor 当前租户的权限码目录内分页查询，按 id 升序；
     * code / name 为子串匹配，空白表示不按该项过滤。
     *
     * @param actor 操作者上下文，取其当前租户
     * @param request 分页参数（pageNum 小于 1 按 1、pageSize 小于 1 按 10）及 code / name 过滤条件
     * @return 当前页权限码选项与过滤后总数
     */
    PageData<AuthCodeOptionVO> page(ActorContext actor, AuthCodePageRequest request);
}
