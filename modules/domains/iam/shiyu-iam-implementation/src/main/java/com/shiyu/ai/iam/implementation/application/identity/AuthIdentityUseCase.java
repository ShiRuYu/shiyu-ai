package com.shiyu.ai.iam.implementation.application.identity;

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
 * 定义 认证 Identity 相关用例的输入、授权和业务结果。
 */
@Slf4j
public final class AuthIdentityUseCase {
    /**
     * 用户仓储，表示当前对象中的对应属性。
     */
    private final UserRepository userRepository;
    /**
     * userScopeRoleRepository 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final UserScopeRoleRepository userScopeRoleRepository;
    /**
     * 租户角色仓储，表示当前对象中的对应属性。
     */
    private final TenantRoleRepository tenantRoleRepository;
    /**
     * 租户仓储，表示当前对象中的对应属性。
     */
    private final TenantRepository tenantRepository;
    /**
     * menuService 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final MenuService menuService;
    /**
     * contextSupport 属性，保存当前对象中的业务数据或协作依赖。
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
     * 执行 认证 Identity 相关业务数据，并返回处理结果。
     *
     * @param userId 当前操作涉及的用户标识。
     * @param roleId 用于定位role的标识。
     * @return 返回本次条件判断是否成立。
     */
    public boolean switchCurrentRole(Long userId, Long roleId) {
        log.info("切换角色, userIdPresent={}, roleIdPresent={}", userId != null, roleId != null);
        try {
            if (userId == null || roleId == null) {
                return false;
            }
            UserBO user = userRepository.selectById(userId);
            if (user == null) {
                log.warn("用户不存在, userIdPresent={}", userId != null);
                return false;
            }
            List<UserScopeRoleBO> assignments = userScopeRoleRepository.selectByUserId(userId);
            Long currentTenantId =
                    contextSupport.resolveCurrentTenantId(user.getExtInfo(), assignments);
            if (currentTenantId == null
                    || assignments == null
                    || assignments.stream()
                            .noneMatch(
                                    item ->
                                            currentTenantId.equals(item.getTenantId())
                                                    && roleId.equals(item.getRoleId())
                                                    && contextSupport.isActiveAssignment(item))) {
                log.warn(
                        "角色不属于当前租户作用域, userIdPresent={}, roleIdPresent={}, tenantSelected={}",
                        userId != null,
                        roleId != null,
                        currentTenantId != null);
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
                log.warn("角色不存在, userIdPresent={}", userId != null);
                return false;
            }
            Map<String, Object> extInfoMap = contextSupport.parseExtInfo(user.getExtInfo());
            LoginContextCodec.applyTo(
                    LoginContextCodec.decode(extInfoMap)
                            .withCurrentRole(
                                    new LoginContext.CurrentRole(
                                            target.getId(), target.getName(), target.getCode())),
                    extInfoMap);
            user.setExtInfo(JSONUtils.toJsonString(extInfoMap));
            if (!userRepository.update(user)) {
                log.warn(
                        "切换角色失败，租户上下文持久化被拒绝, userIdPresent={}, roleIdPresent={}",
                        userId != null,
                        roleId != null);
                return false;
            }
            log.info(
                    "切换角色成功, userIdPresent={}, roleNamePresent={}",
                    userId != null,
                    target.getName() != null);
            saTokenHelper.clearUserContextSession();
            menuService.evictRouteMenuCache(userId);
            return true;
        } catch (Exception e) {
            log.error(
                    "切换角色异常, userIdPresent={}, roleIdPresent={}, errorType={},"
                            + " errorMessageLength={}",
                    userId != null,
                    roleId != null,
                    e.getClass().getSimpleName(),
                    valueLength(e.getMessage()));
            return false;
        }
    }

    /**
     * 执行 认证 Identity 相关业务数据，并返回处理结果。
     *
     * @param userId 当前操作涉及的用户标识。
     * @param tenantId 当前操作涉及的租户标识。
     * @return 返回本次条件判断是否成立。
     */
    public boolean switchCurrentTenant(Long userId, TenantId tenantId) {
        log.info("切换租户, userIdPresent={}, tenantPresent={}", userId != null, tenantId != null);
        try {
            if (tenantId == null) {
                log.warn("切换租户失败，tenantId 为空, userIdPresent={}", userId != null);
                return false;
            }
            UserBO user = userRepository.selectById(userId);
            if (user == null) {
                return false;
            }
            List<UserScopeRoleBO> assignments = userScopeRoleRepository.selectByUserId(userId);
            Map<String, Object> extInfoMap = contextSupport.parseExtInfo(user.getExtInfo());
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
                        "切换租户失败，缺少租户归属或父租户超级管理员权限, userIdPresent={}, tenantPresent={}",
                        userId != null,
                        tenantId != null);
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
                log.warn("切换租户失败，目标租户缺少可用的超级管理员角色");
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
                        "切换租户失败，租户上下文持久化被拒绝, userIdPresent={}, tenantPresent={}",
                        userId != null,
                        tenantId != null);
                return false;
            }
            log.info(
                    "切换租户成功, userIdPresent={}, tenantPresent={}", userId != null, tenantId != null);
            saTokenHelper.clearUserContextSession();
            menuService.evictRouteMenuCache(userId);
            return true;
        } catch (Exception e) {
            log.error(
                    "切换租户异常, userIdPresent={}, tenantPresent={}, errorType={},"
                            + " errorMessageLength={}",
                    userId != null,
                    tenantId != null,
                    e.getClass().getSimpleName(),
                    valueLength(e.getMessage()));
            return false;
        }
    }

    /**
     * 查询 认证 Identity 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param userId 当前操作涉及的用户标识。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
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
                LoginContextCodec.decode(contextSupport.parseExtInfo(user.getExtInfo()));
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

    private static int valueLength(String value) {
        return value == null ? 0 : value.length();
    }
}
