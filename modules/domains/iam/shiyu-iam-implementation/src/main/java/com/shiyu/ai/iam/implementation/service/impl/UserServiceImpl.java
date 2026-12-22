package com.shiyu.ai.iam.implementation.service.impl;

import com.shiyu.ai.common.foundation.api.PageData;
import com.shiyu.ai.common.foundation.api.PageQuery;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.foundation.utils.MapstructUtils;
import com.shiyu.ai.common.foundation.utils.PasswordUtils;
import com.shiyu.ai.iam.implementation.application.identity.AuthTenantContextSupport;
import com.shiyu.ai.iam.implementation.application.identity.LoginContext;
import com.shiyu.ai.iam.implementation.application.identity.LoginContextCodec;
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
import com.shiyu.ai.iam.implementation.utils.ExtInfoSanitizer;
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
 * 用户管理服务实现：维护用户账号及其在各租户下的角色分配（user_scope_role）。
 *
 * <p>管理操作限定在当前租户作用域内（父租户超级管理员切换到子租户的委托场景除外），分配的角色必须属于目标租户；
 * 密码一律编码后入库，重置/修改密码后踢出全部会话，角色变更后失效路由菜单缓存。
 */
@Slf4j
@Service
public class UserServiceImpl implements UserService {
    /**
     * 查询用户详情，并组装其在当前租户下的有效角色与当前角色：当前角色以现行授权关系为准，不信任 extInfo 中的历史值；
     * 父租户超管委托切换到子租户且无普通角色时，回退为该子租户的 tenant_super/super 角色。
     *
     * @param actor 当前操作者上下文；为空时抛 {@link NullPointerException}
     * @param userId 目标用户 ID
     * @return 用户视图（含角色列表、角色 ID 与当前角色）；用户不在当前租户范围且非本人、或委托判定不成立时返回 {@code null}
     */
    @Override
    public UserVO detailView(ActorContext actor, Long userId) {
        UserVO view = MapstructUtils.convert(getUserDetail(requireActor(actor), userId), UserVO.class);
        if (view != null) {
            view.setExtInfo(ExtInfoSanitizer.sanitize(view.getExtInfo()));
        }
        return view;
    }

    /**
     * 在目标租户下创建用户并同步其角色（事务内）。目标租户必填且须为当前租户，角色必须属于该租户；
     * 密码为空时生成默认密码，非空时先做强度校验再编码入库；{@code roleIds} 非空时才写入角色分配。
     *
     * @param actor 当前操作者上下文；为空时抛 {@link NullPointerException}
     * @param request 用户字段（用户名、密码、联系方式、邮箱验证标记等）
     * @param roleIds 要分配的角色 ID 数组，可为空
     * @param targetTenantId 目标租户 ID，须与当前租户一致
     * @return 含 {@code id}（新用户 ID）与 {@code plainPassword}（仅自动生成密码时为明文，否则为 {@code null}）的映射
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
     * 更新当前租户范围内的用户（事务内）：请求中为 {@code null} 的字段保留原值，密码为空保留原密码、非空按明文
     * 做强度校验后重新编码；{@code roleIds} 非 {@code null} 时全量替换其在目标租户下的角色分配。
     *
     * @param actor 当前操作者上下文；为空时抛 {@link NullPointerException}
     * @param userId 目标用户 ID
     * @param request 待更新的用户字段
     * @param roleIds 要分配的角色 ID 数组；为 {@code null} 时不动现有角色
     * @param targetTenantId 目标租户 ID，须与当前租户一致
     * @return 更新成功返回 {@code true}；用户不在当前租户范围或不存在返回 {@code false}；目标租户或角色越界时抛
     *     {@link IllegalArgumentException}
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
     * 角色仓储，维护角色及其菜单/权限码授权。
     */
    private final RoleRepository roleRepository;
    /**
     * 用户-角色范围关系仓储，查用户在各租户/范围下的角色绑定。
     */
    private final UserScopeRoleRepository userScopeRoleRepository;
    /**
     * 租户仓储，查租户及其菜单/权限码授权。
     */
    private final com.shiyu.ai.iam.implementation.port.repository.TenantRepository tenantRepository;
    /**
     * 租户-角色关系仓储，查租户内可用角色。
     */
    private final com.shiyu.ai.iam.implementation.port.repository.TenantRoleRepository
            tenantRoleRepository;
    /**
     * 菜单服务，构建用户可见菜单树。
     */
    private final MenuService menuService;
    /** 重置 / 修改密码后踢出全部会话的会话入口。 */
    private final SaTokenHelper saTokenHelper;

    /**
     * 组装用户管理服务的全部协作依赖。
     *
     * @param userRepository 用户账号仓储。
     * @param roleRepository 角色仓储。
     * @param userScopeRoleRepository 用户在各租户下的角色分配仓储。
     * @param tenantRepository 租户仓储。
     * @param tenantRoleRepository 租户与角色仓储。
     * @param menuService 菜单服务。
     * @param saTokenHelper 重置 / 修改密码后踢出全部会话的会话入口。
     */
    public UserServiceImpl(
            UserRepository userRepository,
            RoleRepository roleRepository,
            UserScopeRoleRepository userScopeRoleRepository,
            com.shiyu.ai.iam.implementation.port.repository.TenantRepository tenantRepository,
            com.shiyu.ai.iam.implementation.port.repository.TenantRoleRepository
                    tenantRoleRepository,
            MenuService menuService,
            SaTokenHelper saTokenHelper) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.userScopeRoleRepository = userScopeRoleRepository;
        this.tenantRepository = tenantRepository;
        this.tenantRoleRepository = tenantRoleRepository;
        this.menuService = menuService;
        this.saTokenHelper = saTokenHelper;
    }

    private UserBO getUserDetail(ActorContext actor, Long userId) {
        log.info("获取用户详情，userId={}", userId);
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
            Map<String, Object> parsedExtInfo;
            try {
                parsedExtInfo =
                        userBO.getExtInfo() == null
                                ? null
                                : JSONUtils.parseMap(userBO.getExtInfo());
            } catch (RuntimeException e) {
                // extInfo 参与委派上下文授权判定，损坏时 fail-closed 抛出并留痕。
                log.warn(
                        "用户 extInfo 解析失败: userId={}, extInfoLength={}, errorType={},"
                                + " errorMessage={}",
                        userId,
                        userBO.getExtInfo().length(),
                        e.getClass().getSimpleName(),
                        e.getMessage());
                throw e;
            }
            LoginContext savedContext = LoginContextCodec.decode(parsedExtInfo);
            Long currentTenantId = actor.tenantId().value();
            List<UserScopeRoleBO> assignments = userScopeRoleRepository.selectByUserId(userId);
            boolean parentSuperAdminSwitch =
                    Objects.equals(actor.userId().value(), userId)
                            && userBO.getStatus() != null
                            && userBO.getStatus() == 1
                            && userBO.getDelFlag() != null
                            && userBO.getDelFlag() == 0
                            && Objects.equals(currentTenantId, savedContext.currentTenantId())
                            && new AuthTenantContextSupport(tenantRepository, tenantRoleRepository)
                                    .isDelegatedTenantContext(
                                            savedContext, assignments, currentTenantId);
            if (!directlyInScope && !parentSuperAdminSwitch) {
                return null;
            }
            Long selectedRoleId =
                    savedContext.currentRole() == null
                            ? null
                            : savedContext.currentRole().roleId();
            String selectedRoleCode =
                    savedContext.currentRole() == null
                            ? null
                            : savedContext.currentRole().roleKey();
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
            Long savedRoleId =
                    savedContext.currentRole() == null
                            ? null
                            : savedContext.currentRole().roleId();
            if (savedRoleId != null && authorizedRoleIds.contains(savedRoleId)) {
                currentRole =
                        roles.stream()
                                .filter(role -> Objects.equals(savedRoleId, role.getId()))
                                .findFirst()
                                .orElse(null);
            }
            if (currentRole == null && !roles.isEmpty()) {
                currentRole = roles.get(0);
            }
            userBO.setCurrentRole(currentRole);
        }

        return userBO;
    }

    /**
     * 分页查询当前租户下的用户，并批量回填每人在当前租户的有效角色 ID（停用或已删除的分配不计）。
     *
     * @param actor 当前操作者上下文，其租户作为查询作用域；为空时抛 {@link NullPointerException}
     * @param username 用户名筛选条件，可为空
     * @param pageNum 页码
     * @param pageSize 每页条数
     * @return 当前页用户视图（含 roleIds）与总条数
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
                userRepository.selectPage(
                        actor.tenantId(),
                        PageQuery.normalizePageNumOrNull(pageNum),
                        PageQuery.normalizePageSizeOrNull(pageSize),
                        username);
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
        userVOs.forEach(
                user -> {
                    user.setRoleIds(userRoleIds.getOrDefault(user.getId(), List.of()));
                    user.setExtInfo(ExtInfoSanitizer.sanitize(user.getExtInfo()));
                });

        return new PageData<>(userVOs, result.getLeft());
    }

    /**
     * 删除用户（事务内）：超级管理员可删无分配/跨租户用户，普通管理员限当前租户范围。
     *
     * @param actor 当前操作者上下文；为空时抛 {@link NullPointerException}
     * @param userId 目标用户 ID
     * @return 删除成功返回 {@code true}；普通管理员目标不在当前租户范围内或用户不存在返回 {@code false}
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean deleteUser(ActorContext actor, Long userId) {
        actor = requireActor(actor);
        log.info("删除用户，userId={}", userId);
        // 超级管理员可删除无租户分配或跨租户用户；普通管理员仍限当前租户范围内用户，
        // 否则无分配用户永远删不掉且误报“用户不存在”。
        if (!actor.platformAdmin() && !userRepository.isUserInScope(userId, actor.tenantId())) {
            return false;
        }
        return userRepository.deleteById(userId);
    }

    private boolean updateUser(
            ActorContext actor, Long userId, UserBO userBO, Long[] roleIds, Long targetTenantId) {
        actor = requireActor(actor);
        log.info("修改用户，userId={}", userId);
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
     * 管理员重置用户密码（事务内）：目标须可管理（在当前租户范围内，或父租户超管切换场景下的本人）。
     * 密码为空时生成随机强密码，非空时做强度校验；编码入库且不改动邮箱验证标记，成功后踢出该用户全部会话。
     *
     * @param actor 当前操作者上下文；为空时抛 {@link NullPointerException}
     * @param userId 目标用户 ID
     * @param password 指定新密码明文；为空表示自动生成
     * @return 新密码明文（供交付用户）；越权、用户不存在或更新失败时返回 {@code null}
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public String resetUserPassword(ActorContext actor, Long userId, String password) {
        actor = requireActor(actor);
        log.info("重置用户密码，userId={}", userId);
        Long currentTenantId = actor.tenantId().value();
        if (!canManageUser(actor, userId, currentTenantId)) {
            log.warn(
                    "拒绝越权重置用户密码，targetUserId={}, actorUserId={}, actorTenantId={}",
                    userId,
                    actor.userId().value(),
                    currentTenantId);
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
            saTokenHelper.logout(userId);
            saTokenHelper.clearUserContextSession();
            log.info("重置密码后已踢出用户会话: userId={}", userId);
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
        // 无角色用户不写 user_scope_role，列表按角色关系过滤会不可见且无法管理：
        // 建号必须至少分配一个角色（前端表单同样必填）。
        if (roleIds == null
                || java.util.Arrays.stream(roleIds).noneMatch(Objects::nonNull)) {
            throw new IllegalArgumentException("新建用户必须至少分配一个角色");
        }
        UserBO createdUser = userRepository.insert(userBO);
        syncUserRoles(actor, createdUser.getId(), roleIds, targetTenantId);
        Map<String, Object> result = new java.util.HashMap<>();
        result.put("id", createdUser.getId());
        result.put("plainPassword", plainPassword);
        return result;
    }

    /**
     * 列出用户在当前租户及其后代租户中的有效角色分配，过滤停用/已删除的分配、租户与角色，以及角色与租户不一致的记录。
     *
     * @param actor 当前操作者上下文；为空时抛 {@link NullPointerException}
     * @param userId 目标用户 ID
     * @return 分配列表（租户、角色名称与编码）；目标不可管理时返回空列表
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
     * 按租户全量替换用户的角色分配（事务内）：先去重并逐项校验——目标租户须可管理（当前租户本身，或平台管理员的后代租户）、
     * 租户须启用、角色须属于该租户；校验通过后仅删除列表中出现的租户的既有分配再逐条插入，不动其他租户的分配
     * （空列表因此不清除任何分配），最后失效该用户的路由菜单缓存。
     *
     * @param actor 当前操作者上下文；为空时抛 {@link NullPointerException}
     * @param userId 目标用户 ID
     * @param assignments 目标分配列表（租户 ID + 角色 ID），为 {@code null} 时按空列表处理
     * @return 替换成功返回 {@code true}；目标不可管理或任一项校验不通过返回 {@code false}（不做任何变更）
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
        if (targetRoleIds.isEmpty()) {
            throw new IllegalArgumentException("用户必须至少保留一个角色");
        }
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
                "用户角色同步成功, userId={}, tenantId={}, roleCount={}",
                userId,
                targetTenantId,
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
     * 本人修改密码（事务内）：目标必须是当前登录用户本人，校验旧密码正确且新密码通过强度校验后编码入库，
     * 成功后踢出全部会话强制重新登录。
     *
     * @param actor 当前操作者上下文；为空时抛 {@link NullPointerException}
     * @param userId 目标用户 ID，须与当前用户一致
     * @param oldPassword 旧密码明文
     * @param newPassword 新密码明文
     * @return 修改成功返回 {@code true}；为他人改密、用户不存在或旧密码错误返回 {@code false}
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean changePassword(
            ActorContext actor, Long userId, String oldPassword, String newPassword) {
        actor = requireActor(actor);
        log.info("修改密码，userId={}", userId);
        Long currentUserId = actor.userId().value();
        if (!currentUserId.equals(userId)) {
            log.warn(
                    "拒绝为其他用户修改密码，requestUserId={}, currentUserId={}",
                    userId,
                    currentUserId);
            return false;
        }
        UserBO userBO = userRepository.selectById(userId);
        if (userBO == null) {
            return false;
        }
        if (!PasswordUtils.matches(oldPassword, userBO.getPassword())) {
            log.warn("旧密码错误，userId={}", userId);
            return false;
        }
        PasswordStrengthValidator.validate(newPassword);
        userBO.setPassword(PasswordUtils.encode(newPassword));
        boolean success = userRepository.update(userBO);

        if (success) {
            // 🔐 修改密码后踢出用户所有会话，强制重新登录
            saTokenHelper.logout(userId);
            saTokenHelper.clearUserContextSession();
            log.info("修改密码后已踢出用户会话: userId={}", userId);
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
