package com.shiyu.ai.iam.implementation.service.impl;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;
import com.shiyu.ai.iam.implementation.port.repository.RoleRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserScopeRoleRepository;
import com.shiyu.ai.iam.implementation.request.RoleRequest;
import com.shiyu.ai.iam.implementation.service.MenuService;
import com.shiyu.ai.iam.implementation.service.RoleService;
import com.shiyu.ai.iam.implementation.vo.RoleVO;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;

import lombok.extern.slf4j.Slf4j;

import org.apache.commons.lang3.tuple.Pair;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 角色管理：角色归属单一租户，跨租户操作仅限平台管理员或父租户超管对启用后代租户；
 * 同时维护角色的菜单权限与用户在租户下的角色分配，相关变更后清理路由菜单缓存。
 */
@Slf4j
@Service
public class RoleServiceImpl implements RoleService {
    /**
     * 查询指定租户的角色列表，可按状态过滤；目标租户超出可管理范围时返回空集合。
     *
     * @param actor 当前操作主体，决定可管理的租户范围
     * @param status 状态过滤条件，可为空
     * @param tenantId 目标租户，为 null 时返回空集合
     * @return 目标租户角色列表，越权或缺租户时为空集合
     */
    @Override
    public List<RoleVO> allRolesView(ActorContext actor, String status, TenantId tenantId) {
        return MapstructUtils.convert(
                getAllRoles(requireActor(actor), status, tenantId), RoleVO.class);
    }

    /**
     * 查询角色详情并回填其菜单权限标识；仅返回启用、未删除且归属目标租户的角色。
     *
     * @param actor 当前操作主体，决定可管理的租户范围
     * @param id 角色标识
     * @param tenantId 角色归属租户
     * @return 角色详情；租户越权、角色不属于该租户或已停用/删除时为 null
     */
    @Override
    public RoleVO detailView(ActorContext actor, Long id, TenantId tenantId) {
        RoleBO role = getRoleDetail(requireActor(actor), id, tenantId);
        return role == null ? null : MapstructUtils.convert(role, RoleVO.class);
    }

    /**
     * 在请求指定且可管理的租户内新建角色，并写入其菜单权限关联，成功后清空路由菜单缓存；
     * 菜单权限须全部在当前租户可见范围内。
     *
     * @param actor 当前操作主体，决定可管理的租户范围
     * @param request 角色名称、编码、归属租户、状态与菜单权限标识等字段
     * @return 创建成功为 true；缺归属租户或目标租户不可管理为 false
     * @throws IllegalArgumentException 菜单不存在、已停用或超出当前租户可见范围时
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean createRole(ActorContext actor, RoleRequest request) {
        return createRole(requireActor(actor), MapstructUtils.convert(request, RoleBO.class));
    }

    /**
     * 更新角色基本信息及菜单权限：角色须在当前租户内，请求租户须与原归属一致、不允许迁移租户；
     * 菜单权限为 null 时不改关联，非 null 时全量替换（先删后插），成功后清空路由菜单缓存。
     *
     * @param actor 当前操作主体，决定可管理的租户范围
     * @param id 待更新角色标识
     * @param request 更新后的角色字段，含归属租户与可选的菜单权限标识
     * @return 更新成功为 true；角色不存在、缺租户或租户不一致为 false
     * @throws IllegalArgumentException 菜单不存在、已停用或超出当前租户可见范围时
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateRole(ActorContext actor, Long id, RoleRequest request) {
        return updateRole(requireActor(actor), id, MapstructUtils.convert(request, RoleBO.class));
    }

    /**
     * 角色仓储，维护角色及其菜单/权限码授权。
     */
    private final RoleRepository roleRepository;
    /**
     * 用户-角色范围关系仓储，查用户在各租户/范围下的角色绑定。
     */
    private final UserScopeRoleRepository userScopeRoleRepository;
    /**
     * 用户仓储，查用户及其角色绑定。
     */
    private final UserRepository userRepository;
    /**
     * 租户仓储，查租户及其菜单/权限码授权。
     */
    private final TenantRepository tenantRepository;
    /**
     * 菜单服务，构建用户可见菜单树。
     */
    private final MenuService menuService;

    /**
     * 注入角色、用户角色分配、用户与租户仓储及菜单服务。
     *
     * @param roleRepository 角色及角色菜单关联仓储
     * @param userScopeRoleRepository 用户在各租户下的角色分配仓储
     * @param userRepository 校验目标用户租户范围的仓储
     * @param tenantRepository 校验目标租户状态与后代范围的仓储
     * @param menuService 角色变更后清理路由菜单缓存的菜单服务
     */
    public RoleServiceImpl(
            RoleRepository roleRepository,
            UserScopeRoleRepository userScopeRoleRepository,
            UserRepository userRepository,
            TenantRepository tenantRepository,
            MenuService menuService) {
        this.roleRepository = roleRepository;
        this.userScopeRoleRepository = userScopeRoleRepository;
        this.userRepository = userRepository;
        this.tenantRepository = tenantRepository;
        this.menuService = menuService;
    }

    /**
     * 分页查询当前租户角色，可按名称过滤，并批量回填每个角色的菜单权限标识。
     *
     * @param actor 当前操作主体，决定查询的租户
     * @param pageNum 页码
     * @param pageSize 每页条数
     * @param name 名称过滤条件，可为空
     * @return 当前页角色（含菜单权限标识）及符合条件的总数
     */
    @Override
    public PageData<RoleVO> getRoleList(
            ActorContext actor, Number pageNum, Number pageSize, String name) {
        requireActor(actor);
        log.info(
                "获取角色列表，pageNum: {}, pageSize: {}, namePresent: {}",
                pageNum,
                pageSize,
                name != null);

        Pair<Long, List<RoleBO>> result =
                roleRepository.selectPage(
                        actor.tenantId(),
                        PageQuery.normalizePageNumOrNull(pageNum),
                        PageQuery.normalizePageSizeOrNull(pageSize),
                        name);
        List<RoleBO> roleBOs = result.getRight();

        // 批量查询菜单权限（修复 N+1 问题）
        List<Long> roleIds = roleBOs.stream().map(RoleBO::getId).toList();
        java.util.Map<Long, List<Long>> roleMenusMap =
                roleRepository.selectMenuIdsByRoleIds(actor.tenantId(), roleIds);
        for (RoleBO roleBO : roleBOs) {
            roleBO.setPermissions(
                    roleMenusMap.getOrDefault(roleBO.getId(), java.util.Collections.emptyList()));
        }

        List<RoleVO> roleVOs = MapstructUtils.convert(roleBOs, RoleVO.class);

        return new PageData<>(roleVOs, result.getLeft());
    }

    private List<RoleBO> getAllRoles(ActorContext actor, String status, TenantId tenantId) {
        log.info("获取所有角色，status: {}, tenantSelected: {}", status, tenantId != null);
        if (tenantId == null) {
            log.warn("拒绝缺少租户的角色查询");
            return List.of();
        }
        if (!isAssignableTenantScope(actor, tenantId)) {
            return List.of();
        }
        return roleRepository.selectAllByTenant(status, tenantId).stream()
                .filter(
                        role ->
                                role != null
                                        && role.getTenantId() != null
                                        && tenantId.value() == role.getTenantId())
                .toList();
    }

    private RoleBO getRoleDetail(ActorContext actor, Long id, TenantId tenantId) {
        if (tenantId == null
                || !isAssignableTenantScope(actor, tenantId)
                || !roleRepository.isRoleOwnedByTenant(id, tenantId)) {
            return null;
        }
        RoleBO role = roleRepository.selectById(id, tenantId);
        if (role == null
                || !id.equals(role.getId())
                || !Long.valueOf(tenantId.value()).equals(role.getTenantId())
                || !Integer.valueOf(1).equals(role.getStatus())
                || !Integer.valueOf(0).equals(role.getDelFlag())) {
            return null;
        }
        List<Long> menuIds =
                roleRepository.selectMenuIdsByRoleId(
                        id, new TenantId(role.getTenantId()), tenantId);
        role.setPermissions(menuIds);
        return role;
    }

    private boolean updateRole(ActorContext actor, Long id, RoleBO roleBO) {
        log.info("修改角色，roleIdPresent: {}", id != null);
        if (roleBO == null || roleBO.getTenantId() == null) {
            log.warn(
                    "拒绝缺少租户的角色更新，roleId={}, actorUserId={}, actorTenantId={}",
                    id,
                    actor.userId().value(),
                    actor.tenantId().value());
            return false;
        }

        RoleBO existingRole = roleRepository.selectById(id, actor.tenantId());
        if (existingRole == null) {
            return false;
        }
        Long targetTenantId = resolveAssignableTenantId(actor, roleBO.getTenantId());
        if (targetTenantId == null || !targetTenantId.equals(existingRole.getTenantId())) {
            return false;
        }
        if (roleBO.getPermissions() != null
                && !areMenusAssignable(actor, roleBO.getPermissions())) {
            throw new IllegalArgumentException("菜单不存在、已停用或超出当前租户可见范围");
        }

        // 保存角色基本信息
        roleBO.setId(id);
        roleBO.setTenantId(targetTenantId);
        boolean success = roleRepository.update(roleBO);

        // 如果提供了permissions，则更新角色-菜单关联
        if (success && roleBO.getPermissions() != null) {
            // 先删除旧的关联
            roleRepository.deleteRoleMenus(
                    id, new TenantId(targetTenantId), new TenantId(targetTenantId));
            // 再插入新的关联，授权关系归属于目标角色租户。
            roleRepository.insertRoleMenus(
                    id,
                    new TenantId(targetTenantId),
                    new TenantId(targetTenantId),
                    roleBO.getPermissions());
        }

        if (success) menuService.evictAllRouteMenuCache();
        return success;
    }

    /**
     * 全量替换角色的菜单权限：角色须归属目标租户、目标租户可管理、菜单须全部可分配，
     * 任一不满足整体拒绝不改动；菜单标识去重后插入，空集合表示清空，成功后清空路由菜单缓存。
     *
     * @param actor 当前操作主体，决定可管理的租户范围
     * @param id 角色标识
     * @param tenantId 角色归属租户
     * @param menuIds 目标菜单标识集合，null 或空表示清空
     * @return 替换成功为 true；角色归属、租户范围或菜单可分配性校验失败为 false
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean replaceRoleMenus(
            ActorContext actor, Long id, TenantId tenantId, List<Long> menuIds) {
        requireActor(actor);
        if (tenantId == null || !roleRepository.isRoleOwnedByTenant(id, tenantId)) {
            return false;
        }
        if (!isAssignableTenantScope(actor, tenantId)) {
            return false;
        }
        if (!areMenusAssignable(actor, menuIds)) {
            return false;
        }
        roleRepository.deleteRoleMenus(id, tenantId, tenantId);
        if (menuIds != null && !menuIds.isEmpty()) {
            roleRepository.insertRoleMenus(
                    id, tenantId, tenantId, menuIds.stream().distinct().toList());
        }
        menuService.evictAllRouteMenuCache();
        return true;
    }

    /**
     * 删除当前租户作用域内的角色及其关联关系，成功后清空路由菜单缓存。
     *
     * @param actor 当前操作主体，决定可删除的租户范围
     * @param id 待删除角色标识
     * @return 删除成功为 true；角色不在当前租户作用域内为 false
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteRole(ActorContext actor, Long id) {
        log.info("删除角色，roleIdPresent: {}", id != null);

        requireActor(actor);
        Long currentTenantId = actor.tenantId().value();
        if (currentTenantId == null || !roleRepository.isRoleInScope(id, actor.tenantId())) {
            return false;
        }
        boolean success = roleRepository.deleteRoleAndRelations(id, actor.tenantId());
        if (success) menuService.evictAllRouteMenuCache();
        return success;
    }

    /**
     * 批量取消用户在目标租户下的该角色：先整体校验角色归属、租户可管理范围及每个用户都在当前租户作用域内，
     * 任一不满足不执行任何删除；通过后逐个删除分配并清理对应用户的路由菜单缓存。
     *
     * @param actor 当前操作主体，决定可管理的租户范围
     * @param roleId 待取消的角色标识
     * @param tenantId 分配所在的租户
     * @param userIds 目标用户标识集合，为空时直接成功
     * @return 取消成功为 true；租户缺失或任一校验失败为 false
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean removeUserRoles(
            ActorContext actor, Long roleId, TenantId tenantId, List<Long> userIds) {
        requireActor(actor);
        log.info(
                "取消分配角色，roleIdPresent: {}, tenantSelected: {}, userCount: {},"
                        + " currentTenantSelected: {}",
                roleId != null,
                tenantId != null,
                userIds == null ? 0 : userIds.size(),
                actor.tenantId() != null);
        if (userIds == null || userIds.isEmpty()) {
            return true;
        }
        if (tenantId == null) {
            log.warn("当前没有作用域租户，跳过角色移除");
            return false;
        }
        if (!roleRepository.isRoleOwnedByTenant(roleId, tenantId)) {
            log.warn(
                    "角色不属于当前租户作用域或已停用，roleId={}, tenantId={}, actorUserId={}, actorTenantId={}",
                    roleId,
                    tenantId.value(),
                    actor.userId().value(),
                    actor.tenantId().value());
            return false;
        }
        if (!isAssignableTenantScope(actor, tenantId)) {
            return false;
        }
        for (Long userId : userIds) {
            if (!userRepository.isUserInScope(userId, actor.tenantId())) {
                log.warn(
                        "目标用户不属于当前租户作用域，userId={}, roleId={}, tenantId={}, actorUserId={}, actorTenantId={}",
                        userId,
                        roleId,
                        tenantId.value(),
                        actor.userId().value(),
                        actor.tenantId().value());
                return false;
            }
        }
        for (Long userId : userIds) {
            userScopeRoleRepository.deleteByUserIdRoleIdAndTenantId(userId, roleId, tenantId);
            menuService.evictRouteMenuCache(userId);
        }
        return true;
    }

    /**
     * 批量为用户在目标租户下分配该角色：先整体校验角色归属、租户可管理范围及每个用户都在当前租户作用域内，
     * 任一不满足不执行任何分配；通过后逐个插入分配并清理对应用户的路由菜单缓存，本层不做重复分配检查。
     *
     * @param actor 当前操作主体，决定可管理的租户范围
     * @param roleId 待分配的角色标识
     * @param tenantId 分配所在的租户
     * @param userIds 目标用户标识集合，为空时直接成功
     * @return 分配成功为 true；租户缺失或任一校验失败为 false
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean assignUserRoles(
            ActorContext actor, Long roleId, TenantId tenantId, List<Long> userIds) {
        requireActor(actor);
        log.info(
                "分配角色，roleIdPresent: {}, tenantSelected: {}, userCount: {}, currentTenantSelected:"
                        + " {}",
                roleId != null,
                tenantId != null,
                userIds == null ? 0 : userIds.size(),
                actor.tenantId() != null);
        if (userIds == null || userIds.isEmpty()) {
            return true;
        }
        if (tenantId == null) {
            log.warn("当前没有作用域租户，跳过角色分配");
            return false;
        }
        if (!roleRepository.isRoleOwnedByTenant(roleId, tenantId)) {
            log.warn(
                    "角色不属于当前租户作用域或已停用，roleId={}, tenantId={}, actorUserId={}, actorTenantId={}",
                    roleId,
                    tenantId.value(),
                    actor.userId().value(),
                    actor.tenantId().value());
            return false;
        }
        if (!isAssignableTenantScope(actor, tenantId)) {
            return false;
        }
        for (Long userId : userIds) {
            if (!userRepository.isUserInScope(userId, actor.tenantId())) {
                log.warn(
                        "目标用户不属于当前租户作用域，userId={}, roleId={}, tenantId={}, actorUserId={}, actorTenantId={}",
                        userId,
                        roleId,
                        tenantId.value(),
                        actor.userId().value(),
                        actor.tenantId().value());
                return false;
            }
        }
        for (Long userId : userIds) {
            UserScopeRoleBO uwr = new UserScopeRoleBO();
            uwr.setUserId(userId);
            uwr.setTenantId(tenantId.value());
            uwr.setRoleId(roleId);
            userScopeRoleRepository.insert(uwr);
            menuService.evictRouteMenuCache(userId);
        }
        return true;
    }

    private boolean createRole(ActorContext actor, RoleBO roleBO) {
        log.info("新增角色");
        if (roleBO == null || roleBO.getTenantId() == null) {
            log.warn("拒绝缺少租户的角色创建");
            return false;
        }
        Long targetTenantId = resolveAssignableTenantId(actor, roleBO.getTenantId());
        if (targetTenantId == null) {
            return false;
        }
        roleBO.setTenantId(targetTenantId);
        if (roleBO.getPermissions() != null
                && !roleBO.getPermissions().isEmpty()
                && !areMenusAssignable(actor, roleBO.getPermissions())) {
            throw new IllegalArgumentException("菜单不存在、已停用或超出当前租户可见范围");
        }

        // 保存角色基本信息
        RoleBO savedRole = roleRepository.insert(roleBO);

        // 如果提供了permissions，则保存角色-菜单关联
        if (roleBO.getPermissions() != null && !roleBO.getPermissions().isEmpty()) {
            roleRepository.insertRoleMenus(
                    savedRole.getId(),
                    new TenantId(targetTenantId),
                    new TenantId(targetTenantId),
                    roleBO.getPermissions());
        }
        menuService.evictAllRouteMenuCache();
        return true;
    }

    private boolean areMenusAssignable(ActorContext actor, List<Long> menuIds) {
        Long currentTenantId = requireActor(actor).tenantId().value();
        return roleRepository.areMenusInTenantScope(
                menuIds == null ? List.of() : menuIds, List.of(currentTenantId));
    }

    private Long resolveAssignableTenantId(ActorContext actor, Long requestedTenantId) {
        if (requestedTenantId == null) {
            return null;
        }
        TenantId targetTenantId;
        try {
            targetTenantId = new TenantId(requestedTenantId);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        return isAssignableTenantScope(actor, targetTenantId) ? targetTenantId.value() : null;
    }

    private boolean isAssignableTenantScope(ActorContext actor, TenantId tenantId) {
        if (tenantId == null) {
            return false;
        }
        TenantId currentTenantId = requireActor(actor).tenantId();
        var tenant = tenantRepository.selectById(tenantId.value());
        if (tenant == null) {
            return false;
        }
        if (tenant.getStatus() == null
                || tenant.getStatus() != 1
                || (tenant.getDelFlag() != null && tenant.getDelFlag() != 0)) {
            return false;
        }
        if (currentTenantId.equals(tenantId)) {
            return true;
        }

        // 父租户超级管理员可以查看当前租户的后代租户角色。
        // 普通用户、子租户普通管理员以及兄弟租户均不能跨租户查询。
        if (!actor.platformAdmin() && !actor.parentSuperAdminSwitch()) {
            return false;
        }
        return tenantRepository.selectDescendantIds(currentTenantId).contains(tenantId.value());
    }

    private ActorContext requireActor(ActorContext actor) {
        if (actor == null) {
            throw new IllegalArgumentException("actor context is required");
        }
        return actor;
    }
}
