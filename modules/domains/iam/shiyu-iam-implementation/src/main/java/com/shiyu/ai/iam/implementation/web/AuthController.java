package com.shiyu.ai.iam.implementation.web;

import com.shiyu.ai.common.foundation.api.Result;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.enums.BizResultCode;
import com.shiyu.ai.common.web.auth.ActorContextHttpAdapter;
import com.shiyu.ai.iam.implementation.application.authentication.EmailNotVerifiedException;
import com.shiyu.ai.iam.implementation.application.identity.LoginContext;
import com.shiyu.ai.iam.implementation.application.identity.LoginContextCodec;
import com.shiyu.ai.iam.implementation.handler.LoginRateLimiter;
import com.shiyu.ai.iam.implementation.request.*;
import com.shiyu.ai.iam.implementation.service.AuthService;
import com.shiyu.ai.iam.implementation.service.UserService;
import com.shiyu.ai.iam.implementation.vo.*;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;
import com.shiyu.ai.knowledge.contract.KnowledgeTenantProvisioning;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import lombok.extern.slf4j.Slf4j;

import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 认证端点，前缀 {@code /api/iam/auth}：登录、注册、验证码登录、发送邮箱/短信验证码、忘记密码、刷新令牌与登出，以及当前角色/租户切换、当前用户权限码与可访问租户列表查询。登录、注册和发送验证码受客户端 IP 频率限制；切换与查询类端点依赖当前登录上下文。
 */
@Slf4j
@Tag(name = "Auth", description = "Auth")
@RestController
@RequestMapping("/api/iam/auth")
public class AuthController {

    /**
     * 认证服务门面，委托各认证/身份/会话用例。
     */
    private final AuthService authService;
    /**
     * 用户服务，用户 CRUD、密码与角色绑定。
     */
    private final UserService userService;
    /**
     * 登录限流器，按账号/IP 限制登录尝试频率。
     */
    private final LoginRateLimiter loginRateLimiter;
    /**
     * 知识库租户开通端口，新租户创建时初始化默认知识空间。
     */
    private final KnowledgeTenantProvisioning knowledgeSpaceService;

    /**
     * 注入认证与用户服务、登录限流器，以及知识库租户初始化组件（登录或切换租户/角色成功后初始化该租户的默认空间）。
     *
     * @param authService 登录、注册、验证码、令牌与上下文切换服务
     * @param userService 拼装切换后当前用户详情
     * @param loginRateLimiter 按客户端 IP 限制登录、注册与发送验证码频率
     * @param knowledgeSpaceService 初始化租户在知识库中的默认空间
     */
    public AuthController(
            AuthService authService,
            UserService userService,
            LoginRateLimiter loginRateLimiter,
            KnowledgeTenantProvisioning knowledgeSpaceService) {
        this.authService = authService;
        this.userService = userService;
        this.loginRateLimiter = loginRateLimiter;
        this.knowledgeSpaceService = knowledgeSpaceService;
    }

    /** 用户登录 POST /api/iam/auth/login */
    @Operation(summary = "Login")
    @PostMapping("/login")
    public Result<LoginResponseVO> login(@Valid @RequestBody LoginRequest request) {
        log.info("收到登录请求：usernamePresent={}", request.getUsername() != null);

        String clientIp = loginRateLimiter.getClientIp();
        if (!loginRateLimiter.isAllowed(clientIp)) {
            log.warn("登录频率超限，usernamePresent={}", request.getUsername() != null);
            return Result.fail("登录尝试过于频繁，请稍后再试");
        }

        try {
            if (request.getUsername() == null
                    || request.getUsername().trim().isEmpty()
                    || request.getPassword() == null
                    || request.getPassword().trim().isEmpty()) {
                return Result.fail("Username and password are required");
            }

            LoginResponseVO response =
                    authService.login(
                            request.getUsername(),
                            request.getPassword(),
                            request.getRoleId(),
                            clientIp);

            if (response == null) {
                return Result.fail("Username or password is incorrect.");
            }

            loginRateLimiter.reset(clientIp);
            if (response.getCurrentTenantId() != null) {
                initializeTenantDefaultsWithAuditContext(response);
            }
            return Result.success(response);

        } catch (EmailNotVerifiedException e) {
            // 邮箱未验证是明确的拒绝原因，直接返回，不记为通用登录失败。
            return Result.fail(e.getMessage());
        } catch (Exception e) {
            log.error("登录失败：usernamePresent={}", request.getUsername() != null, e);
            return Result.fail("登录失败");
        }
    }

    /**
     * 登录成功后以登录用户身份初始化当前租户的默认知识空间。
     *
     * @param response 登录响应，提供用户标识、用户名及主租户/当前租户/切换模式以拼装审计上下文。
     */
    private void initializeTenantDefaultsWithAuditContext(LoginResponseVO response) {
        UserContext loginContext = new UserContext();
        loginContext.setUserId(response.getId());
        loginContext.setUsername(response.getUsername());
        loginContext.setHomeTenantId(response.getHomeTenantId());
        loginContext.setCurrentTenantId(response.getCurrentTenantId());
        loginContext.setSwitchMode(response.getSwitchMode());
        TenantId tenantId = new TenantId(response.getCurrentTenantId());
        ActorContextHttpAdapter.runWithContext(
                loginContext,
                tenantId,
                () -> knowledgeSpaceService.initializeTenantDefaults(tenantId));
    }

    /** 注册选项 GET /api/iam/auth/register-options：前端据此决定是否展示邮箱验证码。 */
    @Operation(summary = "Register options")
    @GetMapping("/register-options")
    public Result<java.util.Map<String, Boolean>> registerOptions() {
        return Result.success(
                java.util.Map.of(
                        "emailVerificationRequired", authService.isEmailVerificationRequired()));
    }

    /** 用户注册 POST /api/iam/auth/register */
    @Operation(summary = "Register")
    @PostMapping("/register")
    public Result<LoginResponseVO> register(@Valid @RequestBody LoginRequest request) {
        log.info("收到注册请求: usernamePresent={}", request.getUsername() != null);
        String clientIp = loginRateLimiter.getClientIp();
        if (!loginRateLimiter.isAllowed(clientIp)) {
            log.warn("注册频率超限，usernamePresent={}", request.getUsername() != null);
            return Result.fail("注册尝试过于频繁，请稍后再试");
        }
        try {
            LoginResponseVO response =
                    authService.register(
                            request.getUsername(),
                            request.getPassword(),
                            request.getEmail(),
                            request.getCaptchaKey(),
                            request.getCaptcha(),
                            request.getEmailCode());
            return Result.success(response);
        } catch (IllegalArgumentException e) {
            // 具体的失败原因（弱密码、验证码错误、用户名已存在等）直接返回，
            // 这些信息不含他人隐私；用户名已存在时不带用户名，避免反推注册状态。
            return Result.fail(e.getMessage());
        } catch (IllegalStateException e) {
            log.warn("注册失败", e);
            return Result.fail(e.getMessage());
        }
    }

    /** 验证码登录 POST /api/iam/auth/code-login */
    @Operation(summary = "Code Login")
    @PostMapping("/code-login")
    public Result<LoginResponseVO> codeLogin(@Valid @RequestBody CodeLoginRequest request) {
        log.info("收到验证码登录请求");
        try {
            LoginResponseVO response =
                    authService.codeLogin(
                            request.getPhone(), request.getCode(), request.getCaptchaKey());
            return Result.success(response);
        } catch (EmailNotVerifiedException e) {
            // 邮箱未验证是明确的拒绝原因，直接返回。
            return Result.fail(e.getMessage());
        } catch (IllegalArgumentException e) {
            return Result.fail("验证码登录失败，请检查输入");
        } catch (Exception e) {
            log.error("验证码登录失败", e);
            return Result.fail(BizResultCode.ERROR);
        }
    }

    /** 发送邮箱 / 短信验证码 POST /api/iam/auth/send-verification-code */
    @Operation(summary = "Send Verification Code")
    @PostMapping("/send-verification-code")
    public Result<Boolean> sendVerificationCode(
            @Valid @RequestBody SendVerificationCodeRequest request) {
        log.info(
                "收到发送验证码请求: channel={}, recipientPresent={}",
                request.getChannel(),
                request.getRecipient() != null);
        String clientIp = loginRateLimiter.getClientIp();
        if (!loginRateLimiter.isAllowed(clientIp)) {
            log.warn("发送验证码频率超限");
            return Result.fail("请求过于频繁，请稍后再试");
        }
        try {
            authService.sendVerificationCode(
                    request.getChannel(),
                    request.getRecipient(),
                    request.getCaptchaKey(),
                    request.getCaptchaCode());
            return Result.success(true);
        } catch (IllegalArgumentException e) {
            return Result.fail("发送验证码失败，请检查输入");
        } catch (IllegalStateException e) {
            // 未接通邮件 / 短信投递器：明确告诉调用方，而不是静默失败。
            log.warn("验证码通道未配置: channel={}", request.getChannel(), e);
            return Result.fail("验证码通道未配置，请联系管理员");
        }
    }

    /** 忘记密码 POST /api/iam/auth/forget-password */
    @Operation(summary = "Forget Password")
    @PostMapping("/forget-password")
    public Result<Boolean> forgetPassword(@Valid @RequestBody ForgetPasswordRequest request) {
        log.info("收到忘记密码请求: emailPresent={}", request.getEmail() != null);
        try {
            boolean success =
                    authService.forgetPassword(
                            request.getEmail(), request.getNewPassword(),
                            request.getCode(), request.getCaptchaKey());
            return Result.success(success);
        } catch (IllegalArgumentException e) {
            // 具体的失败原因（弱密码、邮箱验证码错误等）直接返回，均不含他人隐私。
            return Result.fail(e.getMessage());
        }
    }

    /** 获取用户权限码 GET /api/iam/auth/codes */
    @Operation(summary = "Get Auth Codes")
    @GetMapping("/codes")
    public Result<List<String>> getAuthCodes() {
        log.info("收到获取权限码请求");
        try {
            UserId userId = new UserId(ActorContextHttpAdapter.userId());
            log.debug("当前登录用户上下文已解析: userId={}", userId.value());
            List<String> codes =
                    authService.getAuthCodesByUserId(
                            ActorContextHttpAdapter.currentActor(), userId);
            return Result.success(codes);

        } catch (Exception e) {
            log.error("获取权限码失败", e);
            return Result.fail("获取权限码失败");
        }
    }

    /** 刷新访问令牌 POST /api/iam/auth/refresh */
    @Operation(summary = "Refresh Token")
    @PostMapping("/refresh")
    public Result<String> refreshToken(@Valid @RequestBody RefreshTokenRequest request) {
        log.info("收到刷新令牌请求");
        try {
            String newAccessToken = authService.refreshToken(request.getAccessToken());
            if (newAccessToken == null) {
                return Result.fail("Invalid access token");
            }
            return Result.success(newAccessToken);
        } catch (Exception e) {
            log.error("刷新令牌失败", e);
            return Result.fail("刷新令牌失败");
        }
    }

    /** 切换当前角色 POST /api/iam/auth/current-role */
    @Operation(summary = "Switch Current Role")
    @PostMapping("/current-role")
    public Result<SwitchContextResponse> switchCurrentRole(
            @Valid @RequestBody SwitchRoleRequest request) {
        log.info("收到切换角色请求");
        long userId = ActorContextHttpAdapter.userId();
        boolean success =
                authService.switchCurrentRole(
                        ActorContextHttpAdapter.currentActor(), request.getRoleId());
        if (!success) return Result.fail("切换角色失败");
        knowledgeSpaceService.initializeTenantDefaults(
                new TenantId(ActorContextHttpAdapter.tenantId()));
        return Result.success(buildSwitchContext(userId));
    }

    /** 切换当前租户 POST /api/iam/auth/switch-tenant */
    @Operation(summary = "Switch Tenant")
    @PostMapping("/switch-tenant")
    public Result<SwitchContextResponse> switchTenant(
            @Valid @RequestBody SwitchTenantRequest request) {
        log.info("收到切换租户请求");
        long userId = ActorContextHttpAdapter.userId();
        TenantId tenantId =
                request.getTenantId() == null ? null : new TenantId(request.getTenantId());
        boolean success =
                authService.switchCurrentTenant(ActorContextHttpAdapter.currentActor(), tenantId);
        if (success) {
            knowledgeSpaceService.initializeTenantDefaults(
                    new TenantId(ActorContextHttpAdapter.tenantId()));
        }
        if (!success) return Result.fail("切换租户失败");
        return Result.success(buildSwitchContext(userId));
    }

    /**
     * 构建切换后的完整上下文响应（消除 N+1 请求）。租户列表只查一次并复用；
     * 切换本身已提交，上下文组装失败时降级为空租户列表并 warn 留痕，
     * 不再把已成功的切换报成整体失败。
     */
    private SwitchContextResponse buildSwitchContext(Long userId) {
        UserVO userVO = userService.detailView(ActorContextHttpAdapter.currentActor(), userId);
        List<TenantInfoVO> tenants;
        try {
            tenants = authService.getUserTenants(ActorContextHttpAdapter.currentActor(), userId);
        } catch (Exception e) {
            log.warn("获取用户租户信息失败，切换上下文降级为空租户列表: userId={}", userId, e);
            tenants = List.of();
        }
        if (userVO != null) {
            userVO.setTenants(tenants);
            if (userVO.getExtInfo() != null) {
                try {
                    LoginContext savedContext = LoginContextCodec.decode(userVO.getExtInfo());
                    if (savedContext.currentTenantId() != null)
                        userVO.setCurrentTenantId(savedContext.currentTenantId());
                    if (savedContext.homeTenantId() != null)
                        userVO.setHomeTenantId(savedContext.homeTenantId());
                    if (savedContext.switchMode() != null)
                        userVO.setSwitchMode(savedContext.switchMode().name());
                } catch (RuntimeException e) {
                    log.warn(
                            "用户 extInfo 解析失败，切换上下文不回填租户字段: userId={},"
                                    + " errorType={}, errorMessage={}",
                            userId,
                            e.getClass().getSimpleName(),
                            e.getMessage());
                }
            }
        }
        return SwitchContextResponse.builder().userInfo(userVO).tenants(tenants).build();
    }


    /** 获取用户租户列表 GET /api/iam/auth/tenants */
    @Operation(summary = "Get User Tenants")
    @GetMapping("/tenants")
    public Result<List<TenantInfoVO>> getUserTenants() {
        log.info("获取用户租户列表");
        long userId = ActorContextHttpAdapter.userId();
        return Result.success(
                authService.getUserTenants(ActorContextHttpAdapter.currentActor(), userId));
    }

    /** 用户登出 POST /api/iam/auth/logout */
    @Operation(summary = "Logout")
    @PostMapping("/logout")
    public Result<String> logout(
            @RequestHeader(value = "Authorization", required = false) String tokenHeader) {
        log.info("收到登出请求");
        try {
            String token = extractTokenFromHeader(tokenHeader);
            if (token != null && !token.trim().isEmpty()) {
                authService.logout(token);
            }
            return Result.success("");
        } catch (Exception e) {
            log.error("登出失败", e);
            return Result.fail("登出失败");
        }
    }

    private String extractTokenFromHeader(String tokenHeader) {
        if (tokenHeader == null || tokenHeader.trim().isEmpty()) return null;
        if (tokenHeader.startsWith("Bearer ")) return tokenHeader.substring(7);
        return tokenHeader;
    }
}
