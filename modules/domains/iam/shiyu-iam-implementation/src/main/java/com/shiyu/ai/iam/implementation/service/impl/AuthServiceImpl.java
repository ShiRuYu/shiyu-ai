package com.shiyu.ai.iam.implementation.service.impl;

import com.shiyu.ai.iam.implementation.application.authentication.AuthAuthenticationUseCase;
import com.shiyu.ai.iam.implementation.application.authorization.AuthPermissionUseCase;
import com.shiyu.ai.iam.implementation.application.identity.AuthIdentityUseCase;
import com.shiyu.ai.iam.implementation.application.identity.AuthTenantContextSupport;
import com.shiyu.ai.iam.implementation.application.identity.LoginContext;
import com.shiyu.ai.iam.implementation.application.recovery.AuthRecoveryUseCase;
import com.shiyu.ai.iam.implementation.application.session.AuthSessionUseCase;
import com.shiyu.ai.iam.implementation.domain.model.RoleBO;
import com.shiyu.ai.iam.implementation.domain.model.TenantBO;
import com.shiyu.ai.iam.implementation.domain.model.UserScopeRoleBO;
import com.shiyu.ai.iam.implementation.port.repository.AuthRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRepository;
import com.shiyu.ai.iam.implementation.port.repository.TenantRoleRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserRepository;
import com.shiyu.ai.iam.implementation.port.repository.UserScopeRoleRepository;
import com.shiyu.ai.iam.implementation.service.AuthService;
import com.shiyu.ai.iam.implementation.service.CaptchaService;
import com.shiyu.ai.iam.implementation.service.MenuService;
import com.shiyu.ai.iam.implementation.service.VerificationCodeChannel;
import com.shiyu.ai.iam.implementation.service.VerificationCodeService;
import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;
import com.shiyu.ai.iam.implementation.vo.LoginResponseVO;
import com.shiyu.ai.iam.implementation.vo.TenantContextVO;
import com.shiyu.ai.iam.implementation.vo.TenantInfoVO;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 认证门面：登录/注册/验证码登录委托认证用例，权限码查询委托授权用例，
 * 角色与租户切换委托身份用例，令牌刷新与注销委托会话用例，找回密码委托恢复用例；
 * 仅邮箱/短信验证码签发在本类先做图形验证码校验。当前租户与当前角色持久化在用户登录上下文中。
 */
@Service
public class AuthServiceImpl implements AuthService {
    /**
     * 认证用例：登录、注册、验证码登录等入口。
     */
    private final AuthAuthenticationUseCase authentication;
    /**
     * 权限用例：菜单与权限码的授权查询。
     */
    private final AuthPermissionUseCase permissions;
    /**
     * 身份用例：租户/角色切换与当前身份组装。
     */
    private final AuthIdentityUseCase identity;
    /**
     * 会话用例：登出、踢出与 session 清理。
     */
    private final AuthSessionUseCase sessions;
    /**
     * 账号恢复用例：找回/重置密码。
     */
    private final AuthRecoveryUseCase recovery;
    /**
     * 租户上下文支持：登录态租户/角色上下文的组装、切换与 session 缓存清理。
     */
    private final AuthTenantContextSupport contextSupport;
    /**
     * 图形验证码服务：只在签发邮箱 / 短信验证码时做人机校验。
     */
    private final CaptchaService captchaService;
    /**
     * 邮箱 / 短信验证码服务。
     */
    private final VerificationCodeService verificationCodeService;

    /**
     * 组装认证门面：按职责拆分的用例在此统一构造并共享同一会话入口。
     *
     * @param authRepository 权限码查询仓储。
     * @param userRepository 用户账号仓储。
     * @param userScopeRoleRepository 用户在各租户下的角色分配仓储。
     * @param tenantRoleRepository 租户与角色仓储。
     * @param tenantRepository 租户仓储。
     * @param menuService 菜单服务。
     * @param captchaService 图形验证码服务。
     * @param verificationCodeService 邮箱 / 短信验证码服务。
     * @param saTokenHelper 登录签发、踢人与 session 上下文清理的会话入口。
     */
    public AuthServiceImpl(
            AuthRepository authRepository,
            UserRepository userRepository,
            UserScopeRoleRepository userScopeRoleRepository,
            TenantRoleRepository tenantRoleRepository,
            TenantRepository tenantRepository,
            MenuService menuService,
            CaptchaService captchaService,
            VerificationCodeService verificationCodeService,
            SaTokenHelper saTokenHelper) {
        this.contextSupport = new AuthTenantContextSupport(tenantRepository, tenantRoleRepository);
        this.captchaService = captchaService;
        this.verificationCodeService = verificationCodeService;
        this.authentication =
                new AuthAuthenticationUseCase(
                        userRepository,
                        userScopeRoleRepository,
                        tenantRoleRepository,
                        captchaService,
                        verificationCodeService,
                        contextSupport,
                        saTokenHelper);
        this.permissions = new AuthPermissionUseCase(authRepository);
        this.identity =
                new AuthIdentityUseCase(
                        userRepository,
                        userScopeRoleRepository,
                        tenantRoleRepository,
                        tenantRepository,
                        menuService,
                        contextSupport,
                        saTokenHelper);
        this.sessions = new AuthSessionUseCase(saTokenHelper);
        this.recovery =
                new AuthRecoveryUseCase(userRepository, verificationCodeService, saTokenHelper);
    }

    /**
     * 用户名密码登录，不指定当前角色与登录 IP，委托四参登录。
     *
     * @param username 登录用户名
     * @param password 登录密码明文，仅用于校验不落库
     * @return 登录响应（含令牌、角色与租户信息），校验失败为 null
     */
    @Override
    public LoginResponseVO login(String username, String password) {
        return login(username, password, null, null);
    }

    /**
     * 用户名密码登录并指定期望的当前角色，委托四参登录。
     *
     * @param username 登录用户名
     * @param password 登录密码明文，仅用于校验不落库
     * @param roleId 期望切换到的当前角色标识，可为 null 表示按已保存上下文解析
     * @return 登录响应（含令牌、角色与租户信息），校验失败为 null
     */
    @Override
    public LoginResponseVO login(String username, String password, Long roleId) {
        return login(username, password, roleId, null);
    }

    /**
     * 用户名密码登录：账号须存在且启用、密码匹配、邮箱未被标记为未验证（历史账号空值放行）；
     * 按已保存上下文解析当前租户与启用角色，父租户超管委派场景可用目标租户超管角色，当前租户停用则失败。
     * 成功后持久化登录上下文、踢掉旧会话并签发新令牌。
     *
     * @param username 登录用户名
     * @param password 登录密码明文，仅用于校验不落库
     * @param roleId 期望的当前角色标识，可为 null
     * @param loginIp 登录 IP，可为 null，缺失时上下文记为 unknown
     * @return 登录响应（含令牌、角色与可切换租户），账号/密码/租户校验失败为 null
     * @throws com.shiyu.ai.iam.implementation.application.authentication.EmailNotVerifiedException 邮箱明确未验证时
     */
    @Override
    public LoginResponseVO login(String username, String password, Long roleId, String loginIp) {
        return authentication.login(username, password, roleId, loginIp);
    }

    /**
     * 按用户名查询其在当前租户下的权限码。
     *
     * @param actor 当前操作主体，提供租户范围
     * @param username 目标用户名
     * @return 权限码集合；无结果或查询异常时为空集合
     */
    @Override
    public List<String> getAuthCodes(ActorContext actor, String username) {
        return permissions.getAuthCodes(actor, username);
    }

    /**
     * 按用户标识查询其在当前租户、当前角色下的权限码；非平台管理员且非父租户超管切换时只能查自己，
     * 超管切换场景按当前角色编码在目标租户查询。
     *
     * @param actor 当前操作主体，提供租户与当前角色，并决定能否查他人
     * @param userId 目标用户标识
     * @return 权限码集合；越权查询他人、无结果或异常时为空集合
     */
    @Override
    public List<String> getAuthCodesByUserId(ActorContext actor, UserId userId) {
        return permissions.getAuthCodesByUserId(actor, userId);
    }

    /**
     * 用旧令牌换取新的访问令牌。
     *
     * @param oldToken 待刷新的旧令牌
     * @return 新访问令牌；旧令牌无效或刷新异常时为 null
     */
    @Override
    public String refreshToken(String oldToken) {
        return sessions.refreshToken(oldToken);
    }

    /**
     * 注销指定令牌对应的会话；令牌无效时静默无操作，不抛异常。
     *
     * @param token 待注销的会话令牌
     */
    @Override
    public void logout(String token) {
        sessions.logout(token);
    }

    /**
     * 在当前租户内切换当前角色：用户须在当前租户有该角色的启用分配，且角色启用、未删除并归属当前租户。
     * 成功后持久化登录上下文，并清理会话上下文与该用户的路由菜单缓存。
     *
     * @param actor 当前操作主体，只能切换自己的角色
     * @param roleId 目标角色标识
     * @return 切换成功为 true；主体与会话不一致、用户/角色不存在、分配无效或持久化失败为 false
     */
    @Override
    public boolean switchCurrentRole(ActorContext actor, Long roleId) {
        return identity.switchCurrentRole(actor, roleId);
    }

    /**
     * 切换当前租户：目标租户须启用；用户在目标租户有启用角色分配，或以本租户超管身份委派进入后代租户/返回本租户。
     * 成功后持久化登录上下文，并清理会话上下文与该用户的路由菜单缓存。
     *
     * @param actor 当前操作主体，只能切换自己的租户
     * @param tenantId 目标租户
     * @return 切换成功为 true；主体与会话不一致、目标停用、无可用角色或不在可委派范围内为 false
     */
    @Override
    public boolean switchCurrentTenant(ActorContext actor, TenantId tenantId) {
        return identity.switchCurrentTenant(actor, tenantId);
    }

    /**
     * 查询用户可切换的租户：只能查自己，操作主体与目标用户不一致时返回空集合；
     * 普通用户返回其有角色分配的租户，本租户超管返回可委派切换的后代租户范围。
     *
     * @param actor 当前操作主体，须与目标用户为同一人
     * @param userId 目标用户标识
     * @return 可切换租户列表，越权查询时为空集合
     */
    @Override
    public List<TenantInfoVO> getUserTenants(ActorContext actor, Long userId) {
        return identity.getUserTenants(actor, userId);
    }

    /**
     * 注册并自动登录：先校验密码强度，再要求邮箱验证码通道已配置（未配置直接报错，不静默放行），
     * 依次校验图形验证码与邮箱验证码、用户名唯一性；密码加密落库、邮箱标记为已验证，
     * 并在默认租户分配普通用户角色后走统一登录签发令牌。
     *
     * @param username 注册用户名，须未被占用
     * @param password 注册密码明文，须满足强度要求，加密后落库
     * @param email 注册邮箱，验证码发送目标
     * @param captchaKey 图形验证码 key
     * @param captchaCode 用户输入的图形验证码
     * @param emailCode 发到注册邮箱的 6 位验证码
     * @return 注册成功后的登录响应
     * @throws IllegalArgumentException 用户名/邮箱为空、密码过弱、验证码错误或用户名已存在时
     * @throws IllegalStateException 邮箱验证码通道未配置时
     */
    @Override
    public LoginResponseVO register(
            String username,
            String password,
            String email,
            String captchaKey,
            String captchaCode,
            String emailCode) {
        return authentication.register(username, password, email, captchaKey, captchaCode, emailCode);
    }

    @Override
    public boolean isEmailVerificationRequired() {
        return authentication.isEmailVerificationRequired();
    }

    /**
     * 短信验证码登录：先校验发到手机号的短信验证码，手机号未注册直接拒绝、不自动创建账号；
     * 通过后走统一登录门禁（邮箱验证、租户与角色解析）并签发令牌。
     *
     * @param phone 已注册的手机号
     * @param code 发到该手机号的 6 位短信验证码
     * @param captchaKey 保留参数（兼容旧调用），本流程不使用，图形验证码在签发短信码时校验
     * @return 登录响应，租户/角色上下文无效时为 null
     * @throws IllegalArgumentException 短信验证码错误/过期或手机号未注册时
     */
    @Override
    public LoginResponseVO codeLogin(String phone, String code, String captchaKey) {
        return authentication.codeLogin(phone, code, captchaKey);
    }

    /**
     * 签发邮箱 / 短信验证码。先过图形验证码（人机校验 + 限流由调用方控制），
     * 再由验证码服务签发并投递。没有接通邮件 / 短信投递器时直接抛错，
     * 绝不签发一个无人能收到的码。
     *
     * @param channel 投递渠道（邮箱 / 短信）。
     * @param recipient 收件人（邮箱地址或手机号）。
     * @param captchaKey 图形验证码 key。
     * @param captchaCode 用户输入的图形验证码。
     */
    @Override
    public void sendVerificationCode(
            VerificationCodeChannel channel,
            String recipient,
            String captchaKey,
            String captchaCode) {
        if (!captchaService.validateCaptcha(captchaKey, captchaCode)) {
            throw new IllegalArgumentException("验证码错误或已过期");
        }
        verificationCodeService.sendCode(channel, recipient);
    }

    /**
     * 凭邮箱验证码重置密码：先校验新密码强度，再校验邮箱验证码并按邮箱定位账号；
     * 密码加密更新且邮箱标记为已验证，成功后踢下线该用户全部会话并清理会话上下文。
     *
     * @param email 注册邮箱
     * @param newPassword 新密码明文，须满足强度要求，加密后落库
     * @param code 发到该邮箱的 6 位验证码
     * @param captchaKey 保留参数（兼容旧调用），本流程不使用
     * @return 密码更新成功为 true
     * @throws IllegalArgumentException 新密码过弱、验证码错误/过期或邮箱未注册时
     */
    @Override
    public boolean forgetPassword(
            String email, String newPassword, String code, String captchaKey) {
        return recovery.forgetPassword(email, newPassword, code, captchaKey);
    }

    private Long resolveCurrentTenantId(String extInfo, List<UserScopeRoleBO> assignments) {
        return contextSupport.resolveCurrentTenantId(extInfo, assignments);
    }

    private boolean hasTenantAssignment(List<UserScopeRoleBO> assignments, Long tenantId) {
        return contextSupport.hasTenantAssignment(assignments, tenantId);
    }

    private boolean isDelegatedTenantContext(
            LoginContext context, List<UserScopeRoleBO> assignments, Long targetTenantId) {
        return contextSupport.isDelegatedTenantContext(context, assignments, targetTenantId);
    }

    private RoleBO findTenantSuperRole(Long tenantId) {
        return contextSupport.findTenantSuperRole(tenantId);
    }

    private boolean isTenantSuperRole(RoleBO role) {
        return contextSupport.isTenantSuperRole(role);
    }

    private Map<String, Object> buildExtInfo(
            String oldExtInfo,
            RoleBO currentRole,
            Long currentTenantId,
            LocalDateTime now,
            String loginIp) {
        return contextSupport.buildExtInfo(oldExtInfo, currentRole, currentTenantId, now, loginIp);
    }

    private List<TenantContextVO> buildSubTenantList(
            List<UserScopeRoleBO> assignments, Long currentTenantId) {
        return contextSupport.buildSubTenantList(assignments, currentTenantId);
    }

    private List<TenantInfoVO> buildTenantList(List<UserScopeRoleBO> assignments) {
        return contextSupport.buildTenantList(assignments);
    }

    private List<TenantInfoVO> buildScopedTenantList(Long scopeRootTenantId, Long returnTenantId) {
        return contextSupport.buildScopedTenantList(scopeRootTenantId, returnTenantId);
    }

    private String buildTenantPath(Long tenantId) {
        return contextSupport.buildTenantPath(tenantId);
    }

    private RoleBO resolveCurrentRoleForTenant(
            Long roleId, List<RoleBO> roles, List<UserScopeRoleBO> assignments, Long tenantId) {
        return contextSupport.resolveCurrentRoleForTenant(roleId, roles, assignments, tenantId);
    }

    private void assignDefaultTenantScopeRole(Long userId) {
        authentication.assignDefaultTenantScopeRole(userId);
    }

    private Map<String, Object> parseExtInfo(String extInfo) {
        return contextSupport.parseExtInfo(extInfo);
    }

    private boolean isActiveAssignment(UserScopeRoleBO assignment) {
        return contextSupport.isActiveAssignment(assignment);
    }

    private boolean isActiveTenant(TenantBO tenant) {
        return contextSupport.isActiveTenant(tenant);
    }
}
