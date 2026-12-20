package com.shiyu.ai.iam.implementation.application.identity;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;
import com.shiyu.ai.iam.implementation.port.repository.TenantRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRoleRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserScopeRoleRepository;
import com.shiyu.ai.iam.implementation.service.MenuService;
import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;
import com.shiyu.ai.iam.implementation.vo.TenantInfoVO;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;

import lombok.extern.slf4j.Slf4j;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 登录身份切换用例：切换当前角色、切换当前租户、列出可切换租户。
 * 切换结果写入用户 ext_info 并持久化，成功后清理 session 中的用户
 * 上下文缓存与路由菜单缓存，下次请求按新身份重新加载。普通用户只能
 * 切到自己有有效角色分配的租户；主租户超级管理员可委派进入其后代
 * 租户，借用目标租户的超级管理员角色。
 */
@Slf4j
public final class AuthIdentityUseCase {
    /**
     * 用户仓储，查用户及其角色绑定。
     */
    private final UserRepository userRepository;
    /**
     * 用户-角色范围关系仓储，查用户在各租户/范围下的角色绑定。
     */
    private final UserScopeRoleRepository userScopeRoleRepository;
    /**
     * 租户-角色关系仓储，查租户内可用角色。
     */
    private final TenantRoleRepository tenantRoleRepository;
    /**
     * 租户仓储，查租户及其菜单/权限码授权。
     */
    private final TenantRepository tenantRepository;
    /**
     * 菜单服务，构建用户可见菜单树。
     */
    private final MenuService menuService;
    /**
     * 租户上下文支持：登录态租户/角色上下文的组装、切换与 session 缓存清理。
     */
    private final AuthTenantContextSupport contextSupport;
    /** 切换租户 / 角色后清理 session 上下文缓存的会话入口。 */
    private final SaTokenHelper saTokenHelper;

    /**
     * 组装租户 / 角色切换与用户租户列表用例的全部协作依赖。
     *
     * @param userRepository 用户账号仓储。
     * @param userScopeRoleRepository 用户在各租户下的角色分配仓储。
     * @param tenantRoleRepository 租户与角色仓储。
     * @param tenantRepository 租户仓储。
     * @param menuService 菜单服务，切换后失效路由菜单缓存。
     * @param contextSupport 租户上下文解析与 ext_info 编解码支持。
     * @param saTokenHelper 切换后清理 session 上下文缓存的会话入口。
     */
    public AuthIdentityUseCase(
            UserRepository userRepository,
            UserScopeRoleRepository userScopeRoleRepository,
            TenantRoleRepository tenantRoleRepository,
            TenantRepository tenantRepository,
            MenuService menuService,
            AuthTenantContextSupport contextSupport,
            SaTokenHelper saTokenHelper) {
        this.userRepository = userRepository;
        this.userScopeRoleRepository = userScopeRoleRepository;
        this.tenantRoleRepository = tenantRoleRepository;
        this.tenantRepository = tenantRepository;
        this.menuService = menuService;
        this.contextSupport = contextSupport;
        this.saTokenHelper = saTokenHelper;
    }

    /**
     * 在当前租户内切换当前角色：目标角色须是用户在当前租户下的有效
     * 分配，且角色本身启用、未删除、属于当前租户。切换后把新角色写入
     * ext_info 持久化，并清理 session 上下文与菜单缓存。
     *
     * @param actor 当前操作主体，只能切换自己的当前角色；存在登录会话时
     *              会话用户须与 actor 一致，否则拒绝
     * @param roleId 目标角色标识，须属于当前租户作用域
     * @return 切换并持久化成功返回 {@code true}；主体为空或与会话不一致、
     *         参数为空、用户或角色不存在、角色不属于当前租户或持久化被拒等
     *         业务拒绝返回 {@code false}；系统异常抛 ServiceException 保留根因
     */
    public boolean switchCurrentRole(ActorContext actor, Long roleId) {
        Long userId = requireSelfActor(actor);
        if (userId == null) {
            return false;
        }
        log.info("切换角色, userId={}, roleId={}", userId, roleId);
        try {
            if (userId == null || roleId == null) {
                return false;
            }
            UserBO user = userRepository.selectById(userId);
            if (user == null) {
                log.warn("切换角色失败，用户不存在, userId={}, roleId={}", userId, roleId);
                return false;
            }
            List<UserScopeRoleBO> assignments = userScopeRoleRepository.selectByUserId(userId);
            Long currentTenantId =
                    contextSupport.resolveCurrentTenantId(userId, user.getExtInfo(), assignments);
            if (currentTenantId == null
                    || assignments == null
                    || assignments.stream()
                            .noneMatch(
                                    item ->
                                            currentTenantId.equals(item.getTenantId())
                                                    && roleId.equals(item.getRoleId())
                                                    && contextSupport.isActiveAssignment(item))) {
                log.warn(
                        "角色不属于当前租户作用域, userId={}, roleId={}, currentTenantId={}",
                        userId,
                        roleId,
                        currentTenantId);
                return false;
            }
            List<RoleBO> roles = userRepository.selectRolesByUserId(userId);
            RoleBO target =
                    roles == null
                            ? null
                            : roles.stream()
                                    .filter(
                                            role ->
                                                    roleId.equals(role.getId())
                                                            && currentTenantId.equals(
                                                                    role.getTenantId())
                                                            && role.getStatus() != null
                                                            && role.getStatus() == 1
                                                            && (role.getDelFlag() == null
                                                                    || role.getDelFlag() == 0))
                                    .findFirst()
                                    .orElse(null);
            if (target == null) {
                log.warn(
                        "切换角色失败，角色不存在或已停用, userId={}, roleId={}, currentTenantId={}",
                        userId,
                        roleId,
                        currentTenantId);
                return false;
            }
            Map<String, Object> extInfoMap =
                    contextSupport.parseExtInfo(userId, user.getExtInfo());
            LoginContextCodec.applyTo(
                    LoginContextCodec.decode(extInfoMap)
                            .withCurrentRole(
                                    new LoginContext.CurrentRole(
                                            target.getId(), target.getName(), target.getCode())),
                    extInfoMap);
            user.setExtInfo(JSONUtils.toJsonString(extInfoMap));
            if (!userRepository.update(user)) {
                log.warn(
                        "切换角色失败，租户上下文持久化被拒绝, userId={}, roleId={}, currentTenantId={}",
                        userId,
                        roleId,
                        currentTenantId);
                return false;
            }
            log.info(
                    "切换角色成功, userId={}, roleId={}, roleName={}",
                    userId,
                    target.getId(),
                    target.getName());
            saTokenHelper.clearUserContextSession();
            menuService.evictRouteMenuCache(userId);
            return true;
        } catch (Exception e) {
            log.error("切换角色异常, userId={}, roleId={}", userId, roleId, e);
            throw new ServiceException("切换角色失败，请稍后重试", e);
        }
    }

    /**
     * 切换当前租户：目标租户须启用。用户在目标租户有有效角色分配时以
     * 该角色（优先沿用原当前角色，否则取标识最小者）普通切换；无分配
     * 时仅主租户超级管理员可委派进入主租户后代范围内的租户，借用其
     * 超级管理员角色并记为父级超管切换模式，已委派在外时只能在当前
     * 租户子树内继续切换或返回主租户。结果写入 ext_info 持久化，
     * 成功后清理 session 上下文与菜单缓存。
     *
     * @param actor 当前操作主体，只能切换自己的当前租户；存在登录会话时
     *              会话用户须与 actor 一致，否则拒绝
     * @param tenantId 目标租户标识
     * @return 切换并持久化成功返回 {@code true}；主体为空或与会话不一致、
     *         目标租户停用、无归属且无委派资格、目标租户缺超级管理员角色
     *         或持久化被拒等业务拒绝返回 {@code false}；系统异常抛
     *         ServiceException 保留根因
     */
    public boolean switchCurrentTenant(ActorContext actor, TenantId tenantId) {
        Long userId = requireSelfActor(actor);
        if (userId == null) {
            return false;
        }
        log.info("切换租户, userId={}, tenantId={}", userId, tenantId);
        try {
            if (tenantId == null) {
                log.warn("切换租户失败，tenantId 为空, userId={}", userId);
                return false;
            }
            UserBO user = userRepository.selectById(userId);
            if (user == null) {
                return false;
            }
            List<UserScopeRoleBO> assignments = userScopeRoleRepository.selectByUserId(userId);
            Map<String, Object> extInfoMap =
                    contextSupport.parseExtInfo(userId, user.getExtInfo());
            LoginContext savedContext = LoginContextCodec.decode(extInfoMap);
            Long homeTenantId = savedContext.homeTenantId();
            if (homeTenantId == null && assignments != null) {
                homeTenantId =
                        assignments.stream()
                                .filter(contextSupport::isActiveAssignment)
                                .map(UserScopeRoleBO::getTenantId)
                                .filter(Objects::nonNull)
                                .findFirst()
                                .orElse(null);
            }
            if (homeTenantId == null) {
                return false;
            }
            Long currentTenantId = savedContext.currentTenantId();
            if (currentTenantId == null) {
                currentTenantId = homeTenantId;
            }
            long targetTenantValue = tenantId.value();
            TenantBO targetTenant = tenantRoleRepository.selectTenantById(tenantId);
            if (!contextSupport.isActiveTenant(targetTenant)) {
                return false;
            }

            List<RoleBO> assignedRoles =
                    assignments == null
                            ? List.of()
                            : assignments.stream()
                                    .filter(
                                            item ->
                                                    Long.valueOf(targetTenantValue)
                                                                    .equals(item.getTenantId())
                                                            && contextSupport.isActiveAssignment(
                                                                    item))
                                    .map(UserScopeRoleBO::getRoleId)
                                    .filter(Objects::nonNull)
                                    .map(tenantRoleRepository::selectRoleById)
                                    .filter(
                                            role ->
                                                    role != null
                                                            && Long.valueOf(targetTenantValue)
                                                                    .equals(role.getTenantId())
                                                            && role.getStatus() != null
                                                            && role.getStatus() == 1
                                                            && (role.getDelFlag() == null
                                                                    || role.getDelFlag() == 0))
                                    .sorted(Comparator.comparing(RoleBO::getId))
                                    .toList();
            Long preferredRoleId =
                    savedContext.currentRole() == null
                            ? null
                            : savedContext.currentRole().roleId();
            RoleBO assignedRole =
                    preferredRoleId == null
                            ? null
                            : assignedRoles.stream()
                                    .filter(role -> preferredRoleId.equals(role.getId()))
                                    .findFirst()
                                    .orElse(null);
            if (assignedRole == null && !assignedRoles.isEmpty()) {
                assignedRole = assignedRoles.get(0);
            }
            final Long homeTenant = homeTenantId;
            boolean homeTenantSuper =
                    assignments != null
                            && assignments.stream()
                                    .filter(
                                            item ->
                                                    homeTenant.equals(item.getTenantId())
                                                            && contextSupport.isActiveAssignment(
                                                                    item))
                                    .map(UserScopeRoleBO::getRoleId)
                                    .map(tenantRoleRepository::selectRoleById)
                                    .anyMatch(
                                            role ->
                                                    role != null
                                                            && homeTenant.equals(role.getTenantId())
                                                            && contextSupport.isTenantSuperRole(role));
            boolean returningHome = homeTenantId.equals(targetTenantValue);
            boolean switchedAwayFromHome = !homeTenantId.equals(currentTenantId);
            if (homeTenantSuper
                    && switchedAwayFromHome
                    && assignedRole == null
                    && !returningHome
                    && !tenantRepository
                            .selectDescendantIds(new TenantId(homeTenantId))
                            .contains(currentTenantId)) {
                return false;
            }
            Long allowedRootTenantId =
                    homeTenantSuper && switchedAwayFromHome ? currentTenantId : homeTenantId;
            boolean targetInAllowedSubtree =
                    tenantRepository
                            .selectDescendantIds(new TenantId(allowedRootTenantId))
                            .contains(targetTenantValue);
            if (homeTenantSuper
                    && switchedAwayFromHome
                    && !returningHome
                    && !targetInAllowedSubtree) {
                return false;
            }
            if (assignedRole == null
                    && !(homeTenantSuper && (returningHome || targetInAllowedSubtree))) {
                log.warn(
                        "切换租户失败，缺少租户归属或父租户超级管理员权限, userId={}, targetTenantId={}, homeTenantId={}, currentTenantId={}",
                        userId,
                        tenantId.value(),
                        homeTenantId,
                        currentTenantId);
                return false;
            }

            boolean switchingChild = !returningHome;
            boolean parentSuperAdminSwitch =
                    switchingChild
                            && assignedRole == null
                            && homeTenantSuper
                            && targetInAllowedSubtree;
            RoleBO role =
                    parentSuperAdminSwitch
                            ? contextSupport.findTenantSuperRole(targetTenantValue)
                            : assignedRole;
            if (parentSuperAdminSwitch
                    && (role == null
                            || !Long.valueOf(targetTenantValue).equals(role.getTenantId())
                            || !contextSupport.isTenantSuperRole(role))) {
                log.warn(
                        "切换租户失败，目标租户缺少可用的超级管理员角色, userId={}, targetTenantId={}",
                        userId,
                        tenantId.value());
                return false;
            }
            LoginContext loginContext =
                    savedContext
                            .withCurrentTenantId(targetTenantValue)
                            .withHomeTenantId(homeTenantId)
                            .withSwitchMode(
                                    parentSuperAdminSwitch
                                            ? LoginContext.SwitchMode.PARENT_SUPER_ADMIN
                                            : LoginContext.SwitchMode.NORMAL)
                            .withSwitchFromTenantId(
                                    parentSuperAdminSwitch ? homeTenantId : null);
            if (role != null) {
                loginContext =
                        loginContext.withCurrentRole(
                                new LoginContext.CurrentRole(
                                        role.getId(), role.getName(), role.getCode()));
            }
            LoginContextCodec.applyTo(loginContext, extInfoMap);
            user.setExtInfo(JSONUtils.toJsonString(extInfoMap));
            if (!userRepository.update(user)) {
                log.warn(
                        "切换租户失败，租户上下文持久化被拒绝, userId={}, targetTenantId={}",
                        userId,
                        tenantId.value());
                return false;
            }
            log.info(
                    "切换租户成功, userId={}, tenantId={}", userId, tenantId);
            saTokenHelper.clearUserContextSession();
            menuService.evictRouteMenuCache(userId);
            return true;
        } catch (Exception e) {
            log.error(
                    "切换租户异常, userId={}, targetTenantId={}",
                    userId,
                    tenantId == null ? null : tenantId.value(),
                    e);
            throw new ServiceException("切换租户失败，请稍后重试", e);
        }
    }

    /**
     * 列出用户可切换到的租户。只能查询自己，actor 与 userId 不一致时
     * 返回空集合。普通用户返回其有效角色分配所在的启用租户；主租户
     * 超级管理员返回主租户整棵子树的启用租户，已委派切换到子租户时
     * 返回当前租户子树并附带返回主租户的入口。
     *
     * @param actor 当前操作主体上下文，须与 userId 为同一用户
     * @param userId 被查询用户的标识
     * @return 可切换租户列表（含层级路径名）；越权查询时为空集合
     */
    public List<TenantInfoVO> getUserTenants(ActorContext actor, Long userId) {
        Objects.requireNonNull(actor, "actor must not be null");
        if (actor.userId() == null || !Objects.equals(actor.userId().value(), userId)) {
            return List.of();
        }
        List<UserScopeRoleBO> assignments = userScopeRoleRepository.selectByUserId(userId);
        List<TenantInfoVO> tenants = contextSupport.buildTenantList(assignments);
        UserBO user = userRepository.selectById(userId);
        if (user == null) {
            return tenants;
        }
        LoginContext savedContext =
                LoginContextCodec.decode(
                        contextSupport.parseExtInfo(userId, user.getExtInfo()));
        Long homeTenantId = savedContext.homeTenantId();
        Long currentTenantId = savedContext.currentTenantId();
        if (currentTenantId == null && actor.tenantId() != null) {
            currentTenantId = actor.tenantId().value();
        }
        if (homeTenantId == null && actor.homeTenantId() != null) {
            homeTenantId = actor.homeTenantId().value();
        }
        final Long resolvedHomeTenantId = homeTenantId;
        boolean homeTenantSuperAdmin =
                resolvedHomeTenantId != null
                        && assignments != null
                        && assignments.stream()
                                .filter(
                                        item ->
                                                resolvedHomeTenantId.equals(item.getTenantId())
                                                        && contextSupport.isActiveAssignment(item))
                                .map(UserScopeRoleBO::getRoleId)
                                .map(tenantRoleRepository::selectRoleById)
                                .anyMatch(
                                        role ->
                                                role != null
                                                        && resolvedHomeTenantId.equals(
                                                                role.getTenantId())
                                                        && contextSupport.isTenantSuperRole(role));
        if (homeTenantSuperAdmin
                && resolvedHomeTenantId != null
                && currentTenantId != null
                && !resolvedHomeTenantId.equals(currentTenantId)) {
            if (!tenantRepository
                    .selectDescendantIds(new TenantId(resolvedHomeTenantId))
                    .contains(currentTenantId)) {
                return tenants;
            }
            return contextSupport.buildScopedTenantList(currentTenantId, resolvedHomeTenantId);
        }
        if (homeTenantSuperAdmin) {
            return contextSupport.buildScopedTenantList(resolvedHomeTenantId, resolvedHomeTenantId);
        }
        return tenants;
    }

    /**
     * 校验切换主体：actor 必须存在，且存在登录会话时会话用户须与 actor 本人一致，
     * 防止借他人标识切换其角色/租户；无会话的内部调用以 actor 为准。
     *
     * @param actor 当前操作主体
     * @return 通过校验的本人用户标识；主体为空或与会话不一致时为 null
     */
    private Long requireSelfActor(ActorContext actor) {
        if (actor == null || actor.userId() == null) {
            log.warn("切换身份拒绝：操作主体为空");
            return null;
        }
        Long sessionUserId = saTokenHelper.currentLoginUserIdOrNull();
        if (sessionUserId != null && sessionUserId > 0
                && !sessionUserId.equals(actor.userId().value())) {
            log.warn(
                    "切换身份拒绝：操作主体与会话用户不一致, actorUserId={}, sessionUserId={}, tenantId={}",
                    actor.userId().value(),
                    sessionUserId,
                    actor.tenantId().value());
            return null;
        }
        return actor.userId().value();
    }

}
