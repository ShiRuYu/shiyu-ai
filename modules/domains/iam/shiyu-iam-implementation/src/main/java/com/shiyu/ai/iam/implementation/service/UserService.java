package com.shiyu.ai.iam.implementation.service;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.iam.implementation.request.UserRequest;
import com.shiyu.ai.iam.implementation.request.UserTenantRoleRequest;
import com.shiyu.ai.iam.implementation.vo.UserTenantAssignmentVO;
import com.shiyu.ai.iam.implementation.vo.UserVO;
import com.shiyu.ai.kernel.context.ActorContext;

import java.util.List;
import java.util.Map;

/**
 * 用户管理服务：用户详情/列表、建号与编辑、管理员重置密码、
 * 跨租户角色分配替换与本人改密。操作限 actor 当前租户作用域内
 * （父租户超级管理员切换时本人为例外）；密码只存编码值，改密与重置后踢掉该用户全部会话。
 */
public interface UserService {
    /**
     * 查询用户详情，roles / roleIds / currentRole 只取当前租户下的有效分配，
     * 不直接信任 extInfo 中保存的历史当前角色。
     * 目标不在 actor 租户作用域内、且不是 actor 本人（或本人委派上下文无效）时返回 null。
     *
     * @param actor 操作者上下文，决定可查看的租户范围
     * @param userId 目标用户 id
     * @return 用户详情，不可见或不存在时返回 null
     */
    UserVO detailView(ActorContext actor, Long userId);

    /**
     * 管理员建号并同步其在目标租户下的角色分配（事务内完成）。
     * targetTenantId 必填且须等于 actor 当前租户，roleIds 须全部归属该租户，否则抛错；
     * 密码为空时生成默认密码，非空时校验强度后编码入库。
     *
     * @param actor 操作者上下文，决定可建号的租户范围
     * @param request 用户名、密码、昵称、邮箱、手机号、状态等建号字段
     * @param roleIds 初始角色 id 数组，可为 null 表示不分配角色
     * @param targetTenantId 角色分配所属租户，须等于 actor 当前租户
     * @return 含新用户 id 的结果；plainPassword 仅在自动生成密码时非空，调用方须安全交付给用户
     */
    Map<String, Object> createUser(
            ActorContext actor, UserRequest request, Long[] roleIds, Long targetTenantId);

    /**
     * 编辑用户，只更新请求中的非空字段，未传字段保持原值；
     * 密码非空时按明文校验强度并重新编码入库。
     * 目标不在 actor 当前租户作用域内返回 false；targetTenantId 必填且须等于 actor 当前租户。
     *
     * @param actor 操作者上下文，决定可编辑的租户范围
     * @param userId 目标用户 id
     * @param request 待更新的用户字段，null 字段不覆盖原值
     * @param roleIds 非 null 时全量同步该用户在目标租户下的角色（空数组表示清空），为 null 时不动角色
     * @param targetTenantId 角色分配所属租户，须等于 actor 当前租户
     * @return 是否更新成功
     */
    boolean updateUser(
            ActorContext actor,
            Long userId,
            UserRequest request,
            Long[] roleIds,
            Long targetTenantId);

    /**
     * 分页查询 actor 当前租户作用域内的用户，每行 roleIds 只含当前租户下的有效角色分配。
     *
     * @param actor 操作者上下文，取其当前租户
     * @param username 用户名筛选条件，空表示不按用户名过滤
     * @param pageNum 页码，从 1 开始
     * @param pageSize 每页条数
     * @return 当前页用户与筛选后总数
     */
    PageData<UserVO> getUserList(
            ActorContext actor, String username, Number pageNum, Number pageSize);

    /**
     * 删除 actor 当前租户作用域内的用户（事务内完成，实际删除方式由用户仓储决定）。
     *
     * @param actor 操作者上下文，取其当前租户作为删除范围
     * @param userId 目标用户 id
     * @return 是否删除成功；用户不在当前租户作用域内时返回 false
     */
    boolean deleteUser(ActorContext actor, Long userId);

    /**
     * 管理员重置用户密码：目标须在 actor 租户作用域内
     * （父租户超级管理员切换时可重置本人），越权或用户不存在返回 null。
     * password 为空时生成随机强密码，非空时校验强度；编码入库成功后踢掉该用户全部会话，
     * 不改变其邮箱验证标记。
     *
     * @param actor 操作者上下文，决定可重置的租户范围
     * @param userId 目标用户 id
     * @param password 指定新明文密码，空表示自动生成
     * @return 新密码明文供管理员交付用户，失败返回 null
     */
    String resetUserPassword(ActorContext actor, Long userId, String password);

    /**
     * 列出用户在 actor 当前租户及其后代租户下的有效角色分配，每项含租户 id/名称与角色 id/名称/编码；
     * 只保留启用且未删除的分配、租户与角色，并剔除角色不归属分配所在租户的记录。
     * 目标须可被 actor 管理（在当前租户作用域内，或父租户超级管理员切换时的本人），否则返回空列表。
     *
     * @param actor 操作者上下文，决定可管理的用户与租户范围
     * @param userId 目标用户 id
     * @return 有效的租户-角色分配列表，目标不可管理时为空列表
     */
    List<UserTenantAssignmentVO> getTenantAssignments(ActorContext actor, Long userId);

    /**
     * 按租户逐个替换用户的角色分配：只重写 assignments 涉及租户下该用户的分配，
     * 未涉及租户的分配不动，assignments 为空时不做变更直接返回 true。
     * 先全量校验再删插：用户须可被 actor 管理，每项租户须可管理
     * （本租户，或平台管理员可见的后代租户）、租户启用且角色归属该租户，
     * 任一不满足返回 false 且不写入；成功后清该用户路由菜单缓存。
     *
     * @param actor 操作者上下文，决定可管理的用户与租户范围
     * @param userId 目标用户 id
     * @param assignments 目标分配列表，每项含租户 id 与角色 id，重复项去重
     * @return 是否替换成功
     */
    boolean replaceTenantAssignments(
            ActorContext actor, Long userId, List<UserTenantRoleRequest> assignments);

    /**
     * 本人修改密码：userId 须等于 actor 本人，否则返回 false。
     * 校验旧密码与新密码强度，编码入库成功后踢掉该用户全部会话。
     *
     * @param actor 操作者上下文，取其用户 id 做本人校验
     * @param userId 目标用户 id，须为 actor 本人
     * @param oldPassword 当前明文密码，用于校验
     * @param newPassword 新明文密码，须满足密码强度要求
     * @return 是否改密成功；非本人、用户不存在或旧密码错误时返回 false
     */
    boolean changePassword(ActorContext actor, Long userId, String oldPassword, String newPassword);
}
