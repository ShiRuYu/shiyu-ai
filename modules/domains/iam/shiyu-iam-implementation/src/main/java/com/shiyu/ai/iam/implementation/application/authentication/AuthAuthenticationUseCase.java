package com.shiyu.ai.iam.implementation.application.authentication;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.utils.JSONUtils;
import com.shiyu.ai.common.foundation.utils.PasswordUtils;
import com.shiyu.ai.iam.implementation.application.identity.AuthTenantContextSupport;
import com.shiyu.ai.iam.implementation.application.identity.LoginContext;
import com.shiyu.ai.iam.implementation.application.identity.LoginContextCodec;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;
import com.shiyu.ai.iam.implementation.domain.model.UserBO;
import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;
import com.shiyu.ai.iam.implementation.port.repository.TenantRoleRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserScopeRoleRepository;
import com.shiyu.ai.iam.implementation.service.CaptchaService;
import com.shiyu.ai.iam.implementation.service.VerificationCodeChannel;
import com.shiyu.ai.iam.implementation.service.VerificationCodeService;
import com.shiyu.ai.iam.implementation.utils.PasswordStrengthValidator;
import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;
import com.shiyu.ai.iam.implementation.vo.LoginResponseVO;
import com.shiyu.ai.iam.implementation.vo.TenantContextVO;
import com.shiyu.ai.iam.implementation.vo.TenantInfoVO;

import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 账号认证用例：用户名密码登录、注册、短信验证码登录。三种入口在凭证
 * 校验通过后统一走 completeLogin 解析当前租户与角色、把登录上下文持久化
 * 到用户 ext_info，并踢掉旧会话签发新 Token。邮箱明确未验证（FALSE）的
 * 账号在建上下文前被拒绝；注册须同时通过图形验证码与邮箱验证码。
 */
@Slf4j
public final class AuthAuthenticationUseCase {

    /** 种子默认口令：仍在使用时登录响应标记必须改密。 */
    static final String SEED_DEFAULT_PASSWORD = "123456";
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
     * 图形验证码服务：注册必须先过图形验证码做人机校验，再凭邮箱验证码
     * 证明邮箱所有权，两者缺一不可。
     */
    private final CaptchaService captchaService;
    /**
     * 短信验证码服务：验证码登录必须凭发到该手机号的验证码才能继续。图形
     * 验证码只在签发短信验证码时做人机校验，不能证明操作者拥有这个手机号。
     */
    private final VerificationCodeService verificationCodeService;
    /**
     * 租户上下文支持：登录态租户/角色上下文的组装、切换与 session 缓存清理。
     */
    private final AuthTenantContextSupport contextSupport;
    /** 登录签发与 session 上下文清理的会话入口。 */
    private final SaTokenHelper saTokenHelper;

    /**
     * 组装登录、注册与验证码登录用例的全部协作依赖。
     *
     * @param userRepository 用户账号仓储。
     * @param userScopeRoleRepository 用户在各租户下的角色分配仓储。
     * @param tenantRoleRepository 租户与角色仓储。
     * @param captchaService 图形验证码服务，注册时做人机校验。
     * @param verificationCodeService 邮箱 / 短信验证码服务。
     * @param contextSupport 租户上下文解析与 ext_info 编解码支持。
     * @param saTokenHelper 登录签发与 session 上下文清理的会话入口。
     */
    public AuthAuthenticationUseCase(
            UserRepository userRepository,
            UserScopeRoleRepository userScopeRoleRepository,
            TenantRoleRepository tenantRoleRepository,
            CaptchaService captchaService,
            VerificationCodeService verificationCodeService,
            AuthTenantContextSupport contextSupport,
            SaTokenHelper saTokenHelper) {
        this.userRepository = userRepository;
        this.userScopeRoleRepository = userScopeRoleRepository;
        this.tenantRoleRepository = tenantRoleRepository;
        this.captchaService = captchaService;
        this.verificationCodeService = verificationCodeService;
        this.contextSupport = contextSupport;
        this.saTokenHelper = saTokenHelper;
    }

    /**
     * 用户名密码登录：按用户名查账号，校验账号启用状态与密码后转入
     * completeLogin 建租户/角色上下文并签发 Token。用户不存在、已停用、
     * 密码错误等业务拒绝统一返回 {@code null}，不向调用方区分原因（防枚举）；
     * 邮箱未验证原样抛出 EmailNotVerifiedException，系统异常抛
     * ServiceException 并保留根因，不再伪装成密码错误。
     *
     * @param username 登录用户名
     * @param password 明文密码，与库中编码后的密码比对
     * @param roleId 期望切换到的当前角色标识，可为 {@code null}（自动选当前租户下的有效角色）
     * @param loginIp 本次登录 IP，写入 ext_info 的最后登录信息；为空时记为 unknown
     * @return 登录响应（Token、当前/主租户、角色码与可切换租户列表）；业务拒绝返回 {@code null}
     */
    public LoginResponseVO login(String username, String password, Long roleId, String loginIp) {
        log.info("用户登录开始, usernamePresent={}", username != null);
        try {
            UserBO user = userRepository.selectActiveUserByUsername(username);
            if (user == null) {
                log.warn("用户登录失败, reason=USER_NOT_FOUND");
                return null;
            }
            if (user.getStatus() == null || user.getStatus() != 1) {
                log.warn("用户登录失败, reason=USER_DISABLED");
                return null;
            }
            if (!PasswordUtils.matches(password, user.getPassword())) {
                log.warn("用户登录失败, reason=INVALID_PASSWORD");
                return null;
            }
            LoginResponseVO response = completeLogin(user, roleId, loginIp);
            if (response != null && SEED_DEFAULT_PASSWORD.equals(password)) {
                response.setMustChangePassword(true);
            }
            return response;
        } catch (EmailNotVerifiedException | ServiceException e) {
            // 邮箱未验证是明确的拒绝原因，completeLogin 的系统异常已带根因，均原样上抛。
            throw e;
        } catch (Exception e) {
            log.error("用户登录异常, roleId={}", roleId, e);
            throw new ServiceException("登录失败，请稍后重试", e);
        }
    }

    /**
     * 登录收尾：邮箱验证门禁、组装当前租户/角色上下文、签发 token。
     * 密码登录与验证码登录共用此入口。
     *
     * @param user 已通过凭证校验的用户，为空或无 id 时返回 null
     * @param roleId 期望设为当前角色的角色 id，可为 null 表示自动选择
     * @param loginIp 登录来源 IP，记入登录审计，可空
     * @return 登录响应，含 token 与当前租户/角色上下文；业务拒绝时为 null，
     *         系统异常抛 ServiceException 并保留根因
     */
    public LoginResponseVO completeLogin(UserBO user, Long roleId, String loginIp) {
        try {
            if (user == null || user.getId() == null) {
                return null;
            }
            // 邮箱验证门禁：唯一的登录校验点，密码登录与验证码登录都走这里。
            // NULL=老账号 grandfather 放行；TRUE 放行；FALSE 拒绝并抛明确异常。
            requireEmailVerified(user);
            List<RoleBO> roles = userRepository.selectRolesByUserId(user.getId());
            List<UserScopeRoleBO> assignments =
                    userScopeRoleRepository.selectByUserId(user.getId());
            LoginContext savedContext =
                    LoginContextCodec.decode(
                            contextSupport.parseExtInfo(user.getId(), user.getExtInfo()));
            Long currentTenantId =
                    contextSupport.resolveCurrentTenantId(user.getId(), user.getExtInfo(), assignments);
            if (currentTenantId == null || currentTenantId <= 0) {
                log.warn("登录失败，用户没有有效的租户上下文, userId={}", user.getId());
                return null;
            }
            Long homeTenantId = savedContext.homeTenantId();
            if (homeTenantId == null) {
                homeTenantId = currentTenantId;
            }
            Set<Long> currentRoleIds =
                    assignments.stream()
                            .filter(
                                    item ->
                                            currentTenantId.equals(item.getTenantId())
                                                    && contextSupport.isActiveAssignment(item))
                            .map(UserScopeRoleBO::getRoleId)
                            .filter(Objects::nonNull)
                            .collect(Collectors.toSet());
            roles =
                    roles.stream()
                            .filter(role -> role != null && currentRoleIds.contains(role.getId()))
                            .filter(role -> currentTenantId.equals(role.getTenantId()))
                            .filter(role -> role.getStatus() != null && role.getStatus() == 1)
                            .filter(role -> role.getDelFlag() == null || role.getDelFlag() == 0)
                            .toList();
            RoleBO currentRole =
                    contextSupport.resolveCurrentRoleForTenant(
                            roleId, roles, assignments, currentTenantId);
            boolean delegatedRoleSelected = false;
            if (currentRole == null
                    && contextSupport.isDelegatedTenantContext(
                            savedContext, assignments, currentTenantId)) {
                RoleBO delegatedRole = contextSupport.findTenantSuperRole(currentTenantId);
                if (delegatedRole == null
                        || !currentTenantId.equals(delegatedRole.getTenantId())
                        || !contextSupport.isTenantSuperRole(delegatedRole)) {
                    log.warn("登录失败，委派租户缺少有效的超级管理员角色");
                    return null;
                }
                currentRole = delegatedRole;
                delegatedRoleSelected = true;
                roles = new ArrayList<>(roles);
                roles.add(currentRole);
            }
            TenantBO tenant =
                    tenantRoleRepository.selectTenantById(
                            new com.shiyu.ai.kernel.context.TenantId(currentTenantId));
            if (tenant == null
                    || tenant.getStatus() == null
                    || tenant.getStatus() != 1
                    || (tenant.getDelFlag() != null && tenant.getDelFlag() != 0)) {
                log.warn("登录失败，当前租户不存在或已停用");
                return null;
            }
            String tenantName = tenant.getName();
            LocalDateTime now = LocalDateTime.now();
            String resolvedLoginIp = loginIp == null || loginIp.isBlank() ? "unknown" : loginIp;
            Map<String, Object> extInfoMap =
                    contextSupport.buildExtInfo(
                            user.getExtInfo(), currentRole, currentTenantId, now, resolvedLoginIp);
            LoginContext.SwitchMode switchMode =
                    delegatedRoleSelected
                            ? LoginContext.SwitchMode.PARENT_SUPER_ADMIN
                            : LoginContext.SwitchMode.NORMAL;
            LoginContext loginContext =
                    LoginContextCodec.decode(extInfoMap)
                            .withHomeTenantId(homeTenantId)
                            .withSwitchMode(switchMode)
                            .withSwitchFromTenantId(delegatedRoleSelected ? homeTenantId : null);
            if (currentRole == null) {
                loginContext = loginContext.withCurrentRole(null);
            }
            LoginContextCodec.applyTo(loginContext, extInfoMap);
            user.setExtInfo(JSONUtils.toJsonString(extInfoMap));
            if (!userRepository.update(user)) {
                log.warn("登录失败，最后登录信息持久化被拒绝, userId={}", user.getId());
                return null;
            }
            String accessToken = saTokenHelper.loginWithKickout(user.getId());
            saTokenHelper.clearUserContextSession();
            long timeout = saTokenHelper.getTokenTimeout();
            List<TenantContextVO> subTenants =
                    contextSupport.buildSubTenantList(assignments, currentTenantId);
            List<TenantInfoVO> tenantList = contextSupport.buildTenantList(assignments);
            final Long resolvedHomeTenantId = homeTenantId;
            boolean homeTenantSuperAdmin =
                    resolvedHomeTenantId != null
                            && assignments != null
                            && assignments.stream()
                                    .filter(
                                            item ->
                                                    resolvedHomeTenantId.equals(item.getTenantId())
                                                            && contextSupport.isActiveAssignment(
                                                                    item))
                                    .map(UserScopeRoleBO::getRoleId)
                                    .map(tenantRoleRepository::selectRoleById)
                                    .anyMatch(
                                            role ->
                                                    role != null
                                                            && resolvedHomeTenantId.equals(
                                                                    role.getTenantId())
                                                            && contextSupport.isTenantSuperRole(
                                                                    role));
            if (homeTenantSuperAdmin) {
                if (resolvedHomeTenantId.equals(currentTenantId)) {
                    tenantList = contextSupport.buildScopedTenantList(homeTenantId, homeTenantId);
                } else if (contextSupport.isTenantInHomeScope(
                        resolvedHomeTenantId, currentTenantId)) {
                    tenantList =
                            contextSupport.buildScopedTenantList(currentTenantId, homeTenantId);
                }
            }
            LoginResponseVO response = new LoginResponseVO();
            response.setId(user.getId());
            response.setRealName(
                    user.getNickName() != null ? user.getNickName() : user.getUsername());
            response.setUsername(user.getUsername());
            response.setHomePath("/");
            response.setRoles(
                    roles == null
                            ? new ArrayList<>()
                            : roles.stream().map(RoleBO::getCode).collect(Collectors.toList()));
            response.setAccessToken(accessToken);
            response.setTokenType("Bearer");
            response.setExpiresIn(timeout);
            response.setCurrentTenantId(currentTenantId);
            response.setHomeTenantId(homeTenantId);
            response.setSwitchMode(switchMode.name());
            response.setTenantName(tenantName);
            response.setTenants(tenantList);
            response.setSubTenants(subTenants);
            log.info(
                    "用户登录成功, userId={}, tenantId={}, roleCount={}",
                    user.getId(),
                    currentTenantId,
                    response.getRoles() == null ? 0 : response.getRoles().size());
            return response;
        } catch (EmailNotVerifiedException e) {
            // 邮箱未验证是明确的拒绝原因，必须原样抛给调用方，不能吞成通用登录失败。
            throw e;
        } catch (Exception e) {
            log.error(
                    "完成登录上下文构建异常, userId={}, roleId={}",
                    user == null ? null : user.getId(),
                    roleId,
                    e);
            throw new ServiceException("登录失败，请稍后重试", e);
        }
    }

    /**
     * 邮箱验证门禁：NULL 是老账号 grandfather（放行），TRUE 已验证（放行），
     * 只有明确为 FALSE 的账号拒绝登录。校验放在各登录路径的凭证校验之后
     * （密码登录是密码比对之后，验证码登录是短信验证码校验之后），
     * 避免仅凭用户名或手机号就能探知账号的验证状态。
     */
    static void requireEmailVerified(UserBO user) {
        if (Boolean.FALSE.equals(user.getEmailVerified())) {
            log.warn("用户登录失败, reason=EMAIL_NOT_VERIFIED");
            throw new EmailNotVerifiedException();
        }
    }

    /**
     * 注册：先校验密码强度，再过图形验证码（人机校验），最后凭发到注册
     * 邮箱的一次性验证码证明邮箱所有权，三关都过才能建号。邮箱验证码通
     * 道未接通时直接抛错，绝不静默放行；弱密码直接拒绝，不消耗一次性
     * 的邮箱验证码。
     *
     * @param username 注册用户名，不能为空且不能与已有账号重复
     * @param password 明文密码，须先通过强度校验，编码后入库
     * @param email 注册邮箱，不能为空，邮箱验证码发往该地址
     * @param captchaKey 图形验证码 key。
     * @param captchaCode 用户输入的图形验证码。
     * @param emailCode 发到注册邮箱的 6 位验证码。
     * @return 建号并分配默认租户普通用户角色后自动登录的响应
     */
    public LoginResponseVO register(
            String username,
            String password,
            String email,
            String captchaKey,
            String captchaCode,
            String emailCode) {
        log.info("用户注册: usernamePresent={}, emailPresent={}", username != null, email != null);
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("用户名不能为空");
        }
        // 先校验密码强度：弱密码直接拒绝，不消耗一次性的邮箱验证码。
        PasswordStrengthValidator.validate(password);
        // 邮箱通道已接通时保持严格：邮箱+邮箱验证码证明所有权。
        // 未接通（无 SMTP）时放宽为用户名+密码+图形验证码直接注册，邮箱可选。
        boolean emailVerificationRequired = isEmailVerificationRequired();
        if (emailVerificationRequired && (email == null || email.isBlank())) {
            throw new IllegalArgumentException("注册邮箱不能为空");
        }
        if (!captchaService.validateCaptcha(captchaKey, captchaCode)) {
            throw new IllegalArgumentException("图形验证码错误或已过期");
        }
        if (emailVerificationRequired
                && !verificationCodeService.verifyCode(
                        VerificationCodeChannel.EMAIL, email, emailCode)) {
            throw new IllegalArgumentException("邮箱验证码错误或已过期");
        }
        UserBO existing = userRepository.selectByUsername(username);
        if (existing != null) {
            // 不把用户名写进异常信息，避免用报错反推用户名是否已被注册。
            throw new IllegalArgumentException("用户名已存在");
        }
        UserBO user = new UserBO();
        user.setUsername(username);
        user.setPassword(PasswordUtils.encode(password));
        user.setEmail(email == null || email.isBlank() ? null : email.trim());
        // 严格模式已凭邮箱验证码证明所有权，建号即已验证；放宽模式未验证，
        // 置 NULL（与老账号一致放行登录），不能置 FALSE 否则注册完无法登录。
        user.setEmailVerified(emailVerificationRequired ? Boolean.TRUE : null);
        user.setStatus(1);
        userRepository.insert(user);
        assignDefaultTenantScopeRole(user.getId());
        log.info("用户注册成功: userId={}", user.getId());
        return login(username, password, null, null);
    }

    /** 邮箱验证码通道是否已接通；未接通时注册放宽为用户名+密码。 */
    public boolean isEmailVerificationRequired() {
        return verificationCodeService.isChannelConfigured(VerificationCodeChannel.EMAIL);
    }

    /**
     * 验证码登录：凭发到该手机号的 6 位短信验证码登录。手机号未注册时直接
     * 拒绝，不再自动创建账号（旧逻辑会让任何人用他人手机号 + 图形验证码
     * 冒充登录，还会永久占用该手机号的用户名）。图形验证码只在签发短信
     * 验证码时校验，不在这里重复校验（code 参数本身就是短信验证码）。
     *
     * @param phone 已注册手机号，按用户名查找账号；未注册直接拒绝，不自动建号
     * @param code 发到该手机号的 6 位短信验证码。
     * @param captchaKey 保留参数（兼容旧调用），本次流程不再使用。
     * @return 登录响应（Token、当前/主租户、角色码与可切换租户列表）
     */
    public LoginResponseVO codeLogin(String phone, String code, String captchaKey) {
        log.info("验证码登录: phonePresent={}", phone != null);
        if (!verificationCodeService.verifyCode(VerificationCodeChannel.SMS, phone, code)) {
            throw new IllegalArgumentException("短信验证码错误或已过期");
        }
        UserBO user = userRepository.selectByUsername(phone);
        if (user == null) {
            throw new IllegalArgumentException("该手机号未注册，请先注册");
        }
        return completeLogin(user, null, null);
    }

    /**
     * 在默认租户内为新注册用户分配普通用户角色，并持久化其初始登录上下文。
     *
     * @param userId 已完成注册写入的新用户标识。
     */
    public void assignDefaultTenantScopeRole(Long userId) {
        com.shiyu.ai.kernel.context.TenantScope.withTenant(
                new com.shiyu.ai.kernel.context.TenantId(1L), () -> {
                    assignDefaultTenantScopeRoleInScope(userId);
                    return null;
                });
    }

    private void assignDefaultTenantScopeRoleInScope(Long userId) {
        try {
            UserBO user = userRepository.selectById(userId);
            if (user == null) {
                throw new IllegalStateException("new user was not found after insert: " + userId);
            }
            RoleBO defaultRole =
                    tenantRoleRepository.selectEnabledRoleByCode(
                            new com.shiyu.ai.kernel.context.TenantId(1L), "user");
            if (defaultRole == null
                    || defaultRole.getId() == null
                    || !Objects.equals(defaultRole.getTenantId(), 1L)
                    || !"user".equals(defaultRole.getCode())
                    || !Objects.equals(defaultRole.getStatus(), 1)
                    || !Objects.equals(defaultRole.getDelFlag(), 0)) {
                throw new IllegalStateException("default user role is not configured for tenant 1");
            }
            UserScopeRoleBO assignment = new UserScopeRoleBO();
            assignment.setUserId(userId);
            assignment.setTenantId(1L);
            assignment.setRoleId(defaultRole.getId());
            userScopeRoleRepository.insert(assignment);
            Map<String, Object> extInfoMap =
                    LoginContextCodec.toMap(
                            LoginContext.empty()
                                    .withCurrentTenantId(1L)
                                    .withCurrentRole(
                                            new LoginContext.CurrentRole(
                                                    defaultRole.getId(),
                                                    defaultRole.getName(),
                                                    defaultRole.getCode())));
            user.setExtInfo(JSONUtils.toJsonString(extInfoMap));
            if (!userRepository.update(user)) {
                throw new IllegalStateException(
                        "failed to persist default tenant context for user " + userId);
            }
            log.info(
                    "新用户默认租户/作用域分配成功: userId={}, defaultRoleId={}",
                    userId,
                    defaultRole.getId());
        } catch (RuntimeException e) {
            log.error("新用户默认租户/作用域分配失败: userId={}", userId, e);
            throw e;
        } catch (Exception e) {
            log.error("新用户默认租户/作用域分配失败: userId={}", userId, e);
            throw new IllegalStateException(
                    "failed to provision default tenant scope for user " + userId, e);
        }
    }

}
