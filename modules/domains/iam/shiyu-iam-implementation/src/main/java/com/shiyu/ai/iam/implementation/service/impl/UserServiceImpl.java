package com.shiyu.ai.iam.implementation.service.impl;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.common.foundation.utils.PasswordUtils;
import com.shiyu.ai.iam.implementation.application.identity.AuthTenantContextSupport;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;
import com.shiyu.ai.iam.implementation.port.repository.RoleRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserScopeRoleRepository;
import com.shiyu.ai.iam.implementation.request.UserRequest;
import com.shiyu.ai.iam.implementation.request.UserTenantRoleRequest;
import com.shiyu.ai.iam.implementation.service.MenuService;
import com.shiyu.ai.iam.implementation.service.UserService;
import com.shiyu.ai.iam.implementation.utils.PasswordStrengthValidator;
import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;
import com.shiyu.ai.iam.implementation.vo.UserTenantAssignmentVO;
import com.shiyu.ai.iam.implementation.vo.UserVO;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;

import lombok.extern.slf4j.Slf4j;

import org.apache.commons.lang3.tuple.Pair;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 提供 用户 的查询、创建、更新及调用服务，协调业务变更和领域协作。
 */
@Slf4j
@Service
public class UserServiceImpl implements UserService {
    /**
     * 查询 用户 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param userId 当前操作涉及的用户标识。
     * @return 返回 用户 相关操作生成的结果数据。
     */
    @Override
    public UserVO detailView(ActorContext actor, Long userId) {
        return MapstructUtils.convert(getUserDetail(requireActor(actor), userId), UserVO.class);
    }

    /**
     * 创建或保存 用户 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param request 封装本次操作所需业务字段的请求对象。
     * @param roleIds 待处理的业务对象标识集合。
     * @param targetTenantId 当前操作涉及的租户标识。
     * @return 返回 用户 相关操作生成的结果数据。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> createUser(
            ActorContext actor, UserRequest request, Long[] roleIds, Long targetTenantId) {
        actor = requireActor(actor);
        requireTargetTenant(targetTenantId);
        return createUser(
                actor, MapstructUtils.convert(request, UserBO.class), roleIds, targetTenantId);
    }

    /**
     * 更新或设置 用户 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param userId 当前操作涉及的用户标识。
     * @param request 封装本次操作所需业务字段的请求对象。
     * @param roleIds 待处理的业务对象标识集合。
     * @param targetTenantId 当前操作涉及的租户标识。
     * @return 返回本次条件判断是否成立。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateUser(
            ActorContext actor,
            Long userId,
            UserRequest request,
            Long[] roleIds,
            Long targetTenantId) {
        actor = requireActor(actor);
        requireTargetTenant(targetTenantId);
        return updateUser(
                actor,
                userId,
                MapstructUtils.convert(request, UserBO.class),
                roleIds,
                targetTenantId);
    }

    private final UserRepository userRepository;
    /**
     * 角色仓储，表示当前对象中的对应属性。
     */
    private final RoleRepository roleRepository;
    /**
     * userScopeRoleRepository 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final UserScopeRoleRepository userScopeRoleRepository;
    /**
     * 租户仓储，表示当前对象中的对应属性。
     */
    private final com.shiyu.ai.iam.implementation.port.repository.TenantRepository tenantRepository;
    /**
     * 租户角色仓储，表示当前对象中的对应属性。
     */
    private final com.shiyu.ai.iam.implementation.port.repository.TenantRoleRepository
            tenantRoleRepository;
    /**
     * menuService 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final MenuService menuService;

    /**
     * 执行 用户 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param userRepository 用于完成本次业务处理的 userRepository 参数。
     * @param roleRepository 用于完成本次业务处理的 roleRepository 参数。
     * @param userScopeRoleRepository 用于完成本次业务处理的 userScopeRoleRepository 参数。
     * @param tenantRepository 用于完成本次业务处理的 tenantRepository 参数。
     * @param tenantRoleRepository 用于完成本次业务处理的 tenantRoleRepository 参数。
     * @param menuService 用于完成本次业务处理的 menuService 参数。
     */
    public UserServiceImpl(
            UserRepository userRepository,
            RoleRepository roleRepository,
            UserScopeRoleRepository userScopeRoleRepository,
            com.shiyu.ai.iam.implementation.port.repository.TenantRepository tenantRepository,
            com.shiyu.ai.iam.implementation.port.repository.TenantRoleRepository
                    tenantRoleRepository,
            MenuService menuService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userScopeRoleRepository = userScopeRoleRepository;
        this.tenantRepository = tenantRepository;
        this.tenantRoleRepository = tenantRoleRepository;
        this.menuService = menuService;
    }

    private UserBO getUserDetail(ActorContext actor, Long userId) {
        log.info("获取用户详情，userIdPresent={}", userId != null);
        if (userId == null) {
            return null;
        }
        boolean directlyInScope = userRepository.isUserInScope(userId, actor.tenantId());
        if (!directlyInScope && !Objects.equals(actor.userId().value(), userId)) {
            return null;
        }
        UserBO userBO = userRepository.selectById(userId);

        if (userBO != null) {
            // 查询并设置用户角色列表
            Map<String, Object> parsedExtInfo =
                    userBO.getExtInfo() == null ? null : JSONUtils.parseMap(userBO.getExtInfo());
            Map<String, Object> extInfoMap = parsedExtInfo == null ? Map.of() : parsedExtInfo;
            Long currentTenantId = actor.tenantId().value();
            List<UserScopeRoleBO> assignments = userScopeRoleRepository.selectByUserId(userId);
            boolean parentSuperAdminSwitch =
                    Objects.equals(actor.userId().value(), userId)
                            && userBO.getStatus() != null
                            && userBO.getStatus() == 1
                            && userBO.getDelFlag() != null
                            && userBO.getDelFlag() == 0
                            && extInfoMap.get("currentTenantId") instanceof Number savedTenantId
                            && Objects.equals(currentTenantId, savedTenantId.longValue())
                            && new AuthTenantContextSupport(tenantRepository, tenantRoleRepository)
                                    .isDelegatedTenantContext(
                                            extInfoMap, assignments, currentTenantId);
            if (!directlyInScope && !parentSuperAdminSwitch) {
                return null;
            }
            Long selectedRoleId = null;
            String selectedRoleCode = null;
            if (extInfoMap.get("currentRole") instanceof Map<?, ?> selectedRole) {
                Object roleId = selectedRole.get("roleId");
                if (roleId instanceof Number) {
                    selectedRoleId = ((Number) roleId).longValue();
                }
                Object roleCode = selectedRole.get("roleKey");
                if (roleCode instanceof String) {
                    selectedRoleCode = (String) roleCode;
                }
            }
            final Long resolvedSelectedRoleId = selectedRoleId;
            boolean selectedAssignedRole =
                    resolvedSelectedRoleId != null
                            && !"tenant_super".equals(selectedRoleCode)
                            && !"super".equals(selectedRoleCode)
                            && assignments.stream()
                                    .anyMatch(
                                            item ->
                                                    Objects.equals(
                                                                    currentTenantId,
                                                                    item.getTenantId())
                                                            && Objects.equals(
                                                                    resolvedSelectedRoleId,
                                                                    item.getRoleId())
                                                            && isActiveAssignment(item));
            if (parentSuperAdminSwitch && !selectedAssignedRole) {
                RoleBO delegatedRole =
                        tenantRoleRepository.selectTenantSuperRole(new TenantId(currentTenantId));
                if (delegatedRole != null
                        && Objects.equals(currentTenantId, delegatedRole.getTenantId())
                        && ("tenant_super".equals(delegatedRole.getCode())
                                || "super".equals(delegatedRole.getCode()))
                        && delegatedRole.getStatus() != null
                        && delegatedRole.getStatus() == 1
                        && (delegatedRole.getDelFlag() == null
                                || delegatedRole.getDelFlag() == 0)) {
                    userBO.setRoles(List.of(delegatedRole));
                    userBO.setRoleIds(List.of(delegatedRole.getId()));
                    userBO.setCurrentRole(delegatedRole);
                    return userBO;
                }
            }
            List<Long> currentRoleIds =
                    assignments.stream()
                            .filter(item -> Objects.equals(currentTenantId, item.getTenantId()))
                            .filter(this::isActiveAssignment)
                            .map(UserScopeRoleBO::getRoleId)
                            .filter(Objects::nonNull)
                            .distinct()
                            .toList();
            List<RoleBO> roles =
                    userRepository.selectRolesByUserId(userId).stream()
                            .filter(role -> role != null && currentRoleIds.contains(role.getId()))
                            .filter(role -> Objects.equals(currentTenantId, role.getTenantId()))
                            .filter(role -> role.getStatus() != null && role.getStatus() == 1)
                            .filter(role -> role.getDelFlag() == null || role.getDelFlag() == 0)
                            .collect(
                                    Collectors.collectingAndThen(
                                            Collectors.toMap(
                                                    RoleBO::getId,
                                                    role -> role,
                                                    (first, ignored) -> first,
                                                    LinkedHashMap::new),
                                            map -> new ArrayList<>(map.values())));
            List<Long> authorizedRoleIds = roles.stream().map(RoleBO::getId).toList();
            userBO.setRoles(roles);
            userBO.setRoleIds(authorizedRoleIds);

            // 当前角色必须以当前租户的授权关系为准，不能直接信任 extInfo 中的历史值。
            RoleBO currentRole = null;
            if (extInfoMap != null && extInfoMap.get("currentRole") instanceof Map<?, ?> roleMap) {
                Object roleId = roleMap.get("roleId");
                if (roleId instanceof Number
                        && authorizedRoleIds.contains(((Number) roleId).longValue())) {
                    currentRole =
                            roles.stream()
                                    .filter(
                                            role ->
                                                    Objects.equals(
                                                            ((Number) roleId).longValue(),
                                                            role.getId()))
                                    .findFirst()
                                    .orElse(null);
                }
            }
            if (currentRole == null && !roles.isEmpty()) {
                currentRole = roles.get(0);
            }
            userBO.setCurrentRole(currentRole);
        }

        return userBO;
    }

    /**
     * 查询 用户 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param username 用于完成本次业务处理的 username 参数。
     * @param pageNum 用于完成本次业务处理的 pageNum 参数。
     * @param pageSize 每页返回的数据数量。
     * @return 返回 用户 相关操作生成的结果数据。
     */
    @Override
    public PageData<UserVO> getUserList(
            ActorContext actor, String username, Number pageNum, Number pageSize) {
        actor = requireActor(actor);
        log.info(
                "获取用户列表，usernamePresent={}, pageNum: {}, pageSize: {}",
                username != null,
                pageNum,
                pageSize);

        Pair<Long, List<UserBO>> result =
                userRepository.selectPage(actor.tenantId(), pageNum, pageSize, username);
        Long currentTenantId = actor.tenantId().value();
        Map<Long, List<Long>> userRoleIds = new java.util.HashMap<>();
        List<Long> userIds =
                result.getRight().stream().map(UserBO::getId).filter(Objects::nonNull).toList();
        Map<Long, List<UserScopeRoleBO>> assignmentsByUser =
                userScopeRoleRepository.selectByUserIds(userIds).stream()
                        .collect(Collectors.groupingBy(UserScopeRoleBO::getUserId));
        result.getRight()
                .forEach(
                        user -> {
                            List<Long> roleIds =
                                    assignmentsByUser.getOrDefault(user.getId(), List.of()).stream()
                                            .filter(
                                                    item ->
                                                            Objects.equals(
                                                                            currentTenantId,
                                                                            item.getTenantId())
                                                                    && item.getStatus() != null
                                                                    && item.getStatus() == 1
                                                                    && (item.getDelFlag() == null
                                                                            || item.getDelFlag()
                                                                                    == 0))
                                            .map(UserScopeRoleBO::getRoleId)
                                            .distinct()
                                            .toList();
                            userRoleIds.put(user.getId(), roleIds);
                        });
        List<UserVO> userVOs = MapstructUtils.convert(result.getRight(), UserVO.class);
        userVOs.forEach(user -> user.setRoleIds(userRoleIds.getOrDefault(user.getId(), List.of())));

        return new PageData<>(userVOs, result.getLeft());
    }

    /**
     * 执行 用户 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteUser(ActorContext actor, Long userId) {
        actor = requireActor(actor);
        log.info("删除用户，userIdPresent={}", userId != null);
        Long currentTenantId = actor.tenantId().value();
        if (!userRepository.isUserInScope(userId, actor.tenantId())) {
            return false;
        }
        return userRepository.deleteById(userId);
    }

    private boolean updateUser(
            ActorContext actor, Long userId, UserBO userBO, Long[] roleIds, Long targetTenantId) {
        actor = requireActor(actor);
        log.info("修改用户，userIdPresent={}", userId != null);
        Long currentTenantId = actor.tenantId().value();
        if (!userRepository.isUserInScope(userId, actor.tenantId())) {
            return false;
        }
        UserBO existingUser = userRepository.selectById(userId);
        if (existingUser == null) {
            return false;
        }
        validateRequestedRoles(actor, roleIds, targetTenantId);

        // 更新接口允许只提交变更字段，避免 null 覆盖已有资料。
        if (userBO.getUsername() == null) userBO.setUsername(existingUser.getUsername());
        if (userBO.getPassword() == null || userBO.getPassword().isBlank()) {
            userBO.setPassword(existingUser.getPassword());
        } else {
            // 非空密码一律按明文处理并重新编码入库：旧逻辑直接透传，导致
            // 管理员编辑用户时提交的明文密码原样存库，且该账号随后无法登录
            // （PasswordUtils.matches 对非 BCrypt 串永远返回 false）。
            PasswordStrengthValidator.validate(userBO.getPassword());
            userBO.setPassword(PasswordUtils.encode(userBO.getPassword()));
        }
        if (userBO.getNickName() == null) userBO.setNickName(existingUser.getNickName());
        if (userBO.getGender() == null) userBO.setGender(existingUser.getGender());
        if (userBO.getAvatar() == null) userBO.setAvatar(existingUser.getAvatar());
        if (userBO.getAddress() == null) userBO.setAddress(existingUser.getAddress());
        if (userBO.getEmail() == null) userBO.setEmail(existingUser.getEmail());
        if (userBO.getPhone() == null) userBO.setPhone(existingUser.getPhone());
        // 邮箱验证标记不传时保持原值；管理员显式传 TRUE/FALSE 时才改，用于线下核实后
        // 标记已验证，或锁定可疑账号。NULL 无法通过这里写回（只表示老账号 grandfather）。
        if (userBO.getEmailVerified() == null) {
            userBO.setEmailVerified(existingUser.getEmailVerified());
        }
        if (userBO.getRemark() == null) userBO.setRemark(existingUser.getRemark());
        if (userBO.getStatus() == null) userBO.setStatus(existingUser.getStatus());
        if (userBO.getDelFlag() == null) userBO.setDelFlag(existingUser.getDelFlag());
        if (userBO.getExtInfo() == null) userBO.setExtInfo(existingUser.getExtInfo());

        userBO.setId(userId);
        boolean updated = userRepository.update(userBO);
        if (updated && roleIds != null) {
            syncUserRoles(actor, userId, roleIds, targetTenantId);
        }
        return updated;
    }

    /**
     * 执行 用户 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public String resetUserPassword(ActorContext actor, Long userId, String password) {
        actor = requireActor(actor);
        log.info("重置用户密码，userIdPresent={}", userId != null);
        Long currentTenantId = actor.tenantId().value();
        if (!canManageUser(actor, userId, currentTenantId)) {
            log.warn(
                    "拒绝越权重置用户密码，userIdPresent={}, tenantSelected={}",
                    userId != null,
                    currentTenantId != null);
            return null;
        }
        UserBO userBO = userRepository.selectById(userId);
        if (userBO == null) {
            return null;
        }

        String newPassword;
        if (password == null || password.isBlank()) {
            // 未指定新密码时自动生成随机强密码，不走强度校验。
            newPassword = PasswordUtils.generateRandomPassword();
        } else {
            PasswordStrengthValidator.validate(password);
            newPassword = password;
        }
        userBO.setPassword(PasswordUtils.encode(newPassword));
        // 重置密码不碰邮箱验证标记：密码重置不改变邮箱所有权。
        // 找回密码（用户凭邮箱验证码自助重置）是另一条路径，成功后置 TRUE。
        boolean success = userRepository.update(userBO);

        if (success) {
            // 🔐 重置密码后踢出用户所有会话，强制重新登录
            SaTokenHelper.getInstance().logout(userId);
            SaTokenHelper.clearUserContextSession();
            log.info("重置密码后已踢出用户会话: userIdPresent={}", userId != null);
        }

        return success ? newPassword : null;
    }

    private Map<String, Object> createUser(
            ActorContext actor, UserBO userBO, Long[] roleIds, Long targetTenantId) {
        actor = requireActor(actor);
        validateRequestedRoles(actor, roleIds, targetTenantId);
        log.info("新增用户: usernamePresent={}", userBO.getUsername() != null);
        // 邮箱验证标记默认不设（NULL=老账号 grandfather，建号后可直接登录）。
        // 理由：管理员建号是可信的线下核实行为，密码由管理员直接设定或系统生成后交付，
        // 邮箱所有权不是这条路径的信任锚；且目前没有针对已建账号的自助邮箱验证流程，
        // 默认 FALSE 会把账号锁死，只能再由管理员改回来。管理员仍可在建号时显式指定
        // TRUE/FALSE（UserRequest.emailVerified），显式值会原样入库。
        String plainPassword = null;
        if (userBO.getPassword() == null || userBO.getPassword().isBlank()) {
            plainPassword = PasswordUtils.generateDefaultPassword();
            userBO.setPassword(PasswordUtils.encode(plainPassword));
        } else {
            PasswordStrengthValidator.validate(userBO.getPassword());
            userBO.setPassword(PasswordUtils.encode(userBO.getPassword()));
        }
        UserBO createdUser = userRepository.insert(userBO);
        if (roleIds != null) {
            syncUserRoles(actor, createdUser.getId(), roleIds, targetTenantId);
        }
        Map<String, Object> result = new java.util.HashMap<>();
        result.put("id", createdUser.getId());
        result.put("plainPassword", plainPassword);
        return result;
    }

    /**
     * 查询 用户 相关业务数据，并返回处理结果。
     *
     * @param actor 当前操作主体上下文，用于确定租户、用户和访问权限。
     * @param userId 当前操作涉及的用户标识。
     * @return 返回符合条件的数据集合；没有匹配项时返回空集合。
     */
    @Override
    public List<UserTenantAssignmentVO> getTenantAssignments(ActorContext actor, Long userId) {
        actor = requireActor(actor);
        Long currentTenantId = actor.tenantId().value();
        if (!canManageUser(actor, userId, currentTenantId)) {
            return List.of();
        }
        List<Long> accessibleTenantIds =
                tenantRepository.selectDescendantIds(new TenantId(currentTenantId));
        List<UserTenantAssignmentVO> result = new ArrayList<>();
        for (UserScopeRoleBO assignment : userScopeRoleRepository.selectByUserId(userId)) {
            if (!isActiveAssignment(assignment)
                    || !accessibleTenantIds.contains(assignment.getTenantId())) {
                continue;
            }
            var tenant =
                    tenantRoleRepository.selectTenantById(new TenantId(assignment.getTenantId()));
            RoleBO role = tenantRoleRepository.selectRoleById(assignment.getRoleId());
            if (tenant == null
                    || role == null
                    || !isActiveTenant(tenant)
                    || !Objects.equals(role.getTenantId(), assignment.getTenantId())
                    || role.getStatus() == null
                    || role.getStatus() != 1
                    || (role.getDelFlag() != null && role.getDelFlag() != 0)) {
                continue;
            }
            UserTenantAssignmentVO item = new UserTenantAssignmentVO();
            item.setTenantId(tenant.getId());
            item.setTenantName(tenant.getName());
            item.setRoleId(role.getId());
            item.setRoleName(role.getName());
            item.setRoleCode(role.getCode());
            result.add(item);
        }
        return result;
    }

    /**
     * 执行 用户 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean replaceTenantAssignments(
            ActorContext actor, Long userId, List<UserTenantRoleRequest> assignments) {
        actor = requireActor(actor);
        Long currentTenantId = actor.tenantId().value();
        if (!canManageUser(actor, userId, currentTenantId)) {
            return false;
        }

        List<UserTenantRoleRequest> target =
                assignments == null
                        ? List.of()
                        : assignments.stream()
                                .filter(Objects::nonNull)
                                .filter(
                                        item ->
                                                item.getTenantId() != null
                                                        && item.getRoleId() != null)
                                .collect(
                                        Collectors.collectingAndThen(
                                                Collectors.toMap(
                                                        item ->
                                                                item.getTenantId()
                                                                        + ":"
                                                                        + item.getRoleId(),
                                                        item -> item,
                                                        (first, ignored) -> first,
                                                        LinkedHashMap::new),
                                                map -> new ArrayList<>(map.values())));
        for (UserTenantRoleRequest item : target) {
            if (!isTenantManageable(actor, currentTenantId, item.getTenantId())) {
                return false;
            }
            var tenant = tenantRoleRepository.selectTenantById(new TenantId(item.getTenantId()));
            if (!isActiveTenant(tenant)
                    || !roleRepository.isRoleOwnedByTenant(
                            item.getRoleId(),
                            new com.shiyu.ai.kernel.context.TenantId(item.getTenantId()))) {
                return false;
            }
        }

        /*
         * 目标租户是独立作用域。父租户管理员给子租户分配角色时，只能
         * 替换目标子租户的关系，不能把父租户自己的超级管理员关系删掉，
         * 否则当前用户会失去切回父租户的能力。
         */
        target.stream()
                .map(UserTenantRoleRequest::getTenantId)
                .distinct()
                .forEach(
                        tenantId ->
                                userScopeRoleRepository.deleteByUserIdAndTenantId(
                                        userId,
                                        new com.shiyu.ai.kernel.context.TenantId(tenantId)));

        for (UserTenantRoleRequest item : target) {
            UserScopeRoleBO assignment = new UserScopeRoleBO();
            assignment.setUserId(userId);
            assignment.setRoleId(item.getRoleId());
            // 角色和用户授权关系归属于目标租户，父租户仅负责授权操作。
            assignment.setTenantId(item.getTenantId());
            userScopeRoleRepository.insert(assignment);
        }
        menuService.evictRouteMenuCache(userId);
        return true;
    }

    /**
     * 当前操作者是否可以管理指定用户。
     *
     * <p>父租户超级管理员切换到子租户后，用户本身通常没有该子租户的 user_scope_role 记录（当前用户是被委托为子租户超管），因此不能 只用
     * isUserInScope(currentTenantId) 判断。
     */
    private boolean canManageUser(ActorContext actor, Long userId, Long currentTenantId) {
        if (userId == null || currentTenantId == null) {
            return false;
        }
        if (userRepository.isUserInScope(
                userId, new com.shiyu.ai.kernel.context.TenantId(currentTenantId))) {
            return true;
        }
        if (!actor.parentSuperAdminSwitch()
                || !Objects.equals(actor.userId().value(), userId)) {
            return false;
        }
        return actor.homeTenantId() != null
                && userRepository.isUserInScope(userId, actor.homeTenantId());
    }

    /** 当前租户只能操作自身，或由当前租户超级管理员操作其后代租户。 兄弟租户和其他根租户永远不在可管理范围内。 */
    private boolean isTenantManageable(
            ActorContext actor, Long currentTenantId, Long targetTenantId) {
        if (currentTenantId == null || targetTenantId == null) {
            return false;
        }
        if (Objects.equals(currentTenantId, targetTenantId)) {
            return true;
        }
        if (!actor.platformAdmin()) {
            return false;
        }
        return tenantRepository
                .selectDescendantIds(new TenantId(currentTenantId))
                .contains(targetTenantId);
    }

    private boolean isActiveAssignment(UserScopeRoleBO item) {
        return item != null
                && item.getStatus() != null
                && item.getStatus() == 1
                && (item.getDelFlag() == null || item.getDelFlag() == 0);
    }

    private boolean isActiveTenant(com.shiyu.ai.iam.implementation.domain.model.TenantBO tenant) {
        return tenant != null
                && tenant.getStatus() != null
                && tenant.getStatus() == 1
                && (tenant.getDelFlag() == null || tenant.getDelFlag() == 0);
    }

    /** roleIds 不属于 users 表，必须同步到当前租户作用域下的关系表。 */
    private void syncUserRoles(
            ActorContext actor, Long userId, Long[] roleIds, Long requestedTenantId) {
        actor = requireActor(actor);
        Long targetTenantId = requireTargetTenant(requestedTenantId);
        List<Long> targetRoleIds = validateRequestedRoles(actor, roleIds, targetTenantId);
        if (userRepository.selectById(userId) == null) {
            throw new IllegalArgumentException("用户不属于当前租户作用域");
        }

        userScopeRoleRepository.deleteByUserIdAndTenantId(
                userId, new com.shiyu.ai.kernel.context.TenantId(targetTenantId));

        for (Long roleId : targetRoleIds) {
            UserScopeRoleBO assignment = new UserScopeRoleBO();
            assignment.setUserId(userId);
            assignment.setRoleId(roleId);
            assignment.setTenantId(targetTenantId);
            userScopeRoleRepository.insert(assignment);
        }

        menuService.evictRouteMenuCache(userId);
        log.info(
                "用户角色同步成功, userIdPresent={}, tenantSelected={}, roleCount={}",
                userId != null,
                targetTenantId != null,
                targetRoleIds.size());
    }

    private List<Long> validateRequestedRoles(
            ActorContext actor, Long[] roleIds, Long requestedTenantId) {
        Long targetTenantId = requireTargetTenant(requestedTenantId);
        if (!Objects.equals(actor.tenantId().value(), targetTenantId)) {
            throw new IllegalArgumentException("目标租户不在当前租户可管理范围内");
        }
        List<Long> targetRoleIds =
                roleIds == null
                        ? List.of()
                        : java.util.Arrays.stream(roleIds)
                                .filter(Objects::nonNull)
                                .distinct()
                                .toList();
        for (Long roleId : targetRoleIds) {
            if (!roleRepository.isRoleOwnedByTenant(roleId, new TenantId(targetTenantId))) {
                throw new IllegalArgumentException("角色不属于目标租户: " + roleId);
            }
        }
        return targetRoleIds;
    }

    /**
     * 执行 用户 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param class 用于完成本次业务处理的 class 参数。
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean changePassword(
            ActorContext actor, Long userId, String oldPassword, String newPassword) {
        actor = requireActor(actor);
        log.info("修改密码，userIdPresent={}", userId != null);
        Long currentUserId = actor.userId().value();
        if (!currentUserId.equals(userId)) {
            log.warn(
                    "拒绝为其他用户修改密码，requestUserIdPresent={}, currentUserIdPresent={}",
                    userId != null,
                    currentUserId != null);
            return false;
        }
        UserBO userBO = userRepository.selectById(userId);
        if (userBO == null) {
            return false;
        }
        if (!PasswordUtils.matches(oldPassword, userBO.getPassword())) {
            log.warn("旧密码错误，userIdPresent={}", userId != null);
            return false;
        }
        PasswordStrengthValidator.validate(newPassword);
        userBO.setPassword(PasswordUtils.encode(newPassword));
        boolean success = userRepository.update(userBO);

        if (success) {
            // 🔐 修改密码后踢出用户所有会话，强制重新登录
            SaTokenHelper.getInstance().logout(userId);
            SaTokenHelper.clearUserContextSession();
            log.info("修改密码后已踢出用户会话: userIdPresent={}", userId != null);
        }

        return success;
    }

    private static ActorContext requireActor(ActorContext actor) {
        return Objects.requireNonNull(actor, "actor context is required");
    }

    private Long requireTargetTenant(Long targetTenantId) {
        if (targetTenantId == null || targetTenantId <= 0) {
            throw new IllegalArgumentException("target tenantId is required");
        }
        return targetTenantId;
    }
}
