package com.shiyu.ai.iam.implementation.service;

import com.shiyu.ai.iam.implementation.vo.LoginResponseVO;
import com.shiyu.ai.iam.implementation.vo.TenantInfoVO;
import com.shiyu.ai.kernel.context.ActorContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import java.util.List;

/**
 * 认证与会话服务：账号密码登录、注册、短信验证码登录、找回密码、
 * token 刷新与登出、当前角色/租户切换，以及按用户名查询权限码。
 * 具体流程委托 application 层用例；用户与菜单的管理不在此服务内。
 */
public interface AuthService {

    /**
     * 账号密码登录，当前角色自动选择。校验账号启用、密码匹配与邮箱验证门禁
     * （emailVerified 为 FALSE 时抛未验证异常，NULL 的老账号放行），解析当前租户与角色、
     * 持久化登录上下文后签发 token 并踢掉旧会话。
     * 账号不存在/停用、密码错误或无有效租户上下文等业务拒绝返回 null；
     * 系统异常抛 ServiceException 保留根因，不伪装成密码错误。
     *
     * @param username 登录用户名
     * @param password 明文密码，仅用于校验匹配
     * @return 登录响应（accessToken、角色编码、当前/主租户与可切换租户列表），失败返回 null
     */
    LoginResponseVO login(String username, String password);

    /**
     * 账号密码登录并指定本次当前角色，其余校验与副作用同无 roleId 的登录。
     *
     * @param username 登录用户名
     * @param password 明文密码，仅用于校验匹配
     * @param roleId 期望设为当前角色的角色 id，可为 null 表示自动选择；最终以当前租户下有效分配为准
     * @return 登录响应，失败返回 null
     */
    LoginResponseVO login(String username, String password, Long roleId);

    /**
     * 账号密码登录并记录来源 IP，其余校验与副作用同无 loginIp 的登录。
     *
     * @param username 登录用户名
     * @param password 明文密码，仅用于校验匹配
     * @param roleId 期望设为当前角色的角色 id，可为 null 表示自动选择
     * @param loginIp 登录来源 IP，记入登录审计，可空
     * @return 登录响应，失败返回 null
     */
    LoginResponseVO login(String username, String password, Long roleId, String loginIp);

    /**
     * 查询某用户名在 actor 当前租户范围内的全部权限码字符串。
     * 仅以 actor 的租户限定范围，不校验 username 是否为 actor 本人；无结果返回空列表，
     * 系统异常原样上抛，不伪装成无权限。
     *
     * @param actor 操作者上下文，取其当前租户作为查询范围
     * @param username 目标用户名
     * @return 权限码字符串列表，无结果时为空列表
     */
    List<String> getAuthCodes(ActorContext actor, String username);

    /**
     * 按用户 id 查询其在 actor 当前租户、当前角色下的权限码字符串；无当前角色码时
     * 取该用户在当前租户的全部权限码。非平台管理员、非父租户超级管理员委派切换时
     * 只能查自己，查他人返回空列表；委派切换时按当前角色码在目标租户取码。
     * 系统异常原样上抛，不伪装成无权限；越权查询仍返回空列表。
     *
     * @param actor 操作者上下文，提供当前租户、当前角色码与管理员/委派标记
     * @param userId 目标用户 id
     *
     * @return 权限码字符串列表，越权或无权限时为空列表
     */
    List<String> getAuthCodesByUserId(ActorContext actor, UserId userId);

    /**
     * 用现有 token 换取新的 access token。
     *
     * @param refreshToken 现有 token
     * @return 新 access token，token 无效时返回 null，系统异常抛 ServiceException
     */
    String refreshToken(String refreshToken);

    /**
     * 注销给定 token 的会话；token 无效时静默返回，系统异常抛 ServiceException。
     *
     * @param refreshToken 待注销的 token
     */
    void logout(String refreshToken);

    /**
     * 把用户的当前角色切换为指定角色并持久化到登录上下文，
     * 成功后清会话上下文缓存与该用户的路由菜单缓存。
     * 角色须是用户在当前租户下的有效分配且启用未删除，否则返回 false。
     * 只能切换 actor 自己的角色；存在登录会话时会话用户须与 actor 一致。
     *
     * @param actor 当前操作主体
     * @param roleId 目标角色 id
     * @return 是否切换成功
     */
    boolean switchCurrentRole(ActorContext actor, Long roleId);

    /**
     * 把用户的当前租户切换为目标租户并持久化登录上下文，
     * 成功后清会话上下文缓存与该用户的路由菜单缓存。
     * 目标租户须启用，且用户在该租户有有效角色分配；或用户是主租户超级管理员、
     * 目标是主租户后代租户，此时以目标租户超级管理员角色委派进入。
     * 不满足任一路径返回 false。只能切换 actor 自己的租户；存在登录会话时会话用户须与 actor 一致。
     *
     * @param actor 当前操作主体
     * @param tenantId 目标租户
     * @return 是否切换成功
     */
    boolean switchCurrentTenant(ActorContext actor, TenantId tenantId);

    /**
     * 查询用户可切换到的租户列表。只能查自己，actor 与 userId 不一致时返回空列表。
     * 普通用户返回其有效角色分配所在的启用租户；主租户超级管理员返回主租户子树内
     * 的启用租户，已委派切换到子租户时返回当前租户子树并附带返回主租户的入口。
     *
     * @param actor 操作者上下文，须与 userId 为同一用户
     * @param userId 目标用户 id
     *
     * @return 可切换租户列表，越权查询时为空列表
     */
    List<TenantInfoVO> getUserTenants(ActorContext actor, Long userId);

    /**
     * 注册：先过图形验证码，再凭发到注册邮箱的一次性验证码证明邮箱所有权，
     * 通过后才能建号。邮箱验证码通道未接通时直接抛错，绝不静默放行。
     * 建号后分配默认租户角色并自动登录。
     *
     * @param username 新账号用户名，已存在时抛错
     * @param password 明文密码，须满足密码强度要求，编码后入库
     * @param email 注册邮箱，验证码发往此邮箱，建号即标记已验证
     * @param captchaKey 图形验证码 key
     * @param captchaCode 用户输入的图形验证码
     * @param emailCode 发到注册邮箱的 6 位验证码
     * @return 注册成功后自动登录的登录响应
     */
    /** 注册是否需要邮箱验证码（邮箱通道已接通时为 true）。 */
    boolean isEmailVerificationRequired();

    LoginResponseVO register(
            String username,
            String password,
            String email,
            String captchaKey,
            String captchaCode,
            String emailCode);

    /**
     * 签发邮箱 / 短信验证码。调用方须先过图形验证码（人机校验）。没有接通
     * 邮件 / 短信投递器时直接抛错。
     *
     * @param channel 投递渠道（邮箱 / 短信）。
     * @param recipient 收件人（邮箱地址或手机号）。
     * @param captchaKey 图形验证码 key。
     * @param captchaCode 用户输入的图形验证码。
     */
    void sendVerificationCode(
            com.shiyu.ai.iam.implementation.service.VerificationCodeChannel channel,
            String recipient,
            String captchaKey,
            String captchaCode);

    /**
     * 验证码登录：凭发到该手机号的 6 位短信验证码登录，未注册的手机号直接拒绝。
     * 手机号同时作为用户名查找账号，登录上下文与邮箱验证门禁同密码登录。
     *
     * @param phone 注册手机号（即用户名）
     * @param code 发到该手机号的 6 位短信验证码
     * @param captchaKey 保留参数（兼容旧调用），本次流程不再使用
     * @return 登录响应，验证码错误或手机号未注册时抛错
     */
    LoginResponseVO codeLogin(String phone, String code, String captchaKey);

    /**
     * 找回密码：凭发到注册邮箱的 6 位验证码证明邮箱所有权，通过才能改密码。
     * 先校验新密码强度再验验证码，弱密码不消耗一次性验证码；
     * 成功后标记邮箱已验证并踢掉该用户全部会话。
     *
     * @param email 注册邮箱，验证码发往此邮箱
     * @param newPassword 新明文密码，须满足密码强度要求，编码后入库
     * @param code 发到该邮箱的 6 位验证码
     * @param captchaKey 保留参数（兼容旧调用），本次流程不再使用
     * @return 是否改密成功；验证码错误或邮箱未注册时抛错
     */
    boolean forgetPassword(String email, String newPassword, String code, String captchaKey);
}
