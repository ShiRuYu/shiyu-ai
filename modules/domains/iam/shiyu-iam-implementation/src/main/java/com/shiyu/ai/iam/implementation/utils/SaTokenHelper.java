package com.shiyu.ai.iam.implementation.utils;

import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import cn.dev33.satoken.stp.parameter.SaLoginParameter;

import com.shiyu.ai.iam.implementation.infrastructure.auth.AtomicTokenConsumer;

import com.shiyu.ai.common.foundation.auth.LoginHelper;
import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.context.model.UserContext;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

/**
 * Sa-Token 会话操作的唯一入口：登录签发、踢人、Token 轮换与 session 中
 * UserContext 缓存的读写。由 Spring 容器管理，调用方构造器注入，
 * 不再经静态单例获取，以便单测替换为 mock。
 */
@Slf4j
@Component
public class SaTokenHelper extends LoginHelper {

    /** session 中 UserContext 的键名 */
    private static final String SESSION_KEY_LOGIN_USER = "userContext";

    // ==================== 实现抽象方法 ====================

    /**
     * 为用户签发新 Token 登录，不踢出其已有会话（允许并发登录）。
     *
     * @param userId 登录用户标识
     * @return 新签发的 Token 值
     */
    @Override
    public String login(Long userId) {
        StpUtil.login(userId);
        return StpUtil.getTokenValue();
    }

    /**
     * 踢出用户全部已有会话后重新登录签发 Token，同一用户同时只保留
     * 本次会话。账号密码登录走此入口。
     *
     * @param userId 登录用户标识
     * @return 新签发的 Token 值
     */
    @Override
    public String loginWithKickout(Long userId) {
        StpUtil.kickout(userId);
        StpUtil.login(userId);
        return StpUtil.getTokenValue();
    }

    /**
     * 按用户标识注销该用户的全部会话。
     *
     * @param userId 需要整体注销的用户标识。
     */
    @Override
    public void logout(Long userId) {
        StpUtil.logout(userId);
    }

    /**
     * 仅注销指定的 Token。
     *
     * @param token 需要注销的 Token。
     */
    @Override
    public void logoutToken(String token) {
        StpUtil.logoutByTokenValue(token);
    }

    /**
     * 由 Token 反查其所属用户标识，不校验当前请求上下文。
     *
     * @param token 待反查的 Token
     * @return Token 所属用户标识；Token 无效或已过期时返回 {@code null}；
     *         存储等系统异常抛 ServiceException 保留根因，不伪装成 token 无效
     */
    @Override
    public Long getUserIdByToken(String token) {
        try {
            Object loginId = StpUtil.getLoginIdByToken(token);
            if (loginId != null) {
                return Long.parseLong(loginId.toString());
            }
        } catch (NotLoginException | NumberFormatException e) {
            // token 无效/过期或 loginId 非数字属业务拒绝，按无登录态处理。
            log.warn("从 Token 中获取用户 ID 失败: {}", e.getMessage());
        } catch (RuntimeException e) {
            log.error("从 Token 中获取用户 ID 异常", e);
            throw new ServiceException("Token 反查失败，请稍后重试", e);
        }
        return null;
    }

    /**
     * 由 Token 反查登录态当前操作租户：先以 Token 反查登录用户，再读该用户
     * 账号 Session 中缓存的 UserContext，取其 currentTenantId（业务数据过滤
     * 口径），并校验上下文用户与 Token 所属用户一致，防止串用他人上下文。
     *
     * <p>UserContext 在登录后首个 HTTP 请求时才写入 Session；在此之前或切换
     * 租户后缓存被清除的窗口内反查不到租户，返回 {@code null} 由调用方
     * fail-closed 处理。Token 反查的系统异常沿用 getUserIdByToken 口径上抛
     * ServiceException，不伪装成无租户。
     *
     * @param token 待反查的 Token，空白时直接返回 {@code null}
     * @return 当前操作租户标识；Token 无效、Session 或上下文缺失、上下文用户
     *         与 Token 不一致时返回 {@code null}
     */
    @Override
    public Long getTenantIdByToken(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        Long userId = getUserIdByToken(token.trim());
        if (userId == null) {
            return null;
        }
        // isCreate=false：只读已有账号 Session，不为反查新建空 Session。
        SaSession session = StpUtil.getSessionByLoginId(userId, false);
        if (session == null) {
            return null;
        }
        Object cached = session.get(SESSION_KEY_LOGIN_USER);
        if (!(cached instanceof UserContext userContext)
                || !userId.equals(userContext.getUserId())) {
            return null;
        }
        return userContext.getCurrentTenantId();
    }

    /**
     * 仅轮换指定的 Token。
     *
     * @param token 当前需要轮换的 Token。
     * @return 新生成的 Token；原 Token 无效时返回 {@code null}。
     */
    @Override
    public String refreshToken(String token) {
        Long userId = getUserIdByToken(token);
        if (userId == null) return null;
        if (!(SaManager.getSaTokenDao() instanceof AtomicTokenConsumer)) {
            // DAO 未实现原子消费属配置问题：刷新不可用须可见，不能伪装成 token 无效。
            log.warn("Token 刷新不可用：SaTokenDao 未实现原子消费, userId={}", userId);
            return null;
        }
        StpUtil.login(
                userId,
                SaLoginParameter.create()
                        .setIsConcurrent(true)
                        .setIsShare(false));
        String replacement = StpUtil.getTokenValue();
        try {
            if (consumePersistedToken(token, userId)) return replacement;
        } catch (RuntimeException failure) {
            revokeIssuedToken(replacement, userId);
            throw failure;
        }
        // 原 token 已被消费/撤销（并发刷新或重放），新 token 撤销后按刷新失败处理。
        log.warn("Token 刷新失败：原 token 已失效或已被消费, userId={}", userId);
        revokeIssuedToken(replacement, userId);
        return null;
    }

    private boolean consumePersistedToken(String token, Long expectedUserId) {
        Object dao = SaManager.getSaTokenDao();
        if (!(dao instanceof AtomicTokenConsumer consumer)) return false;
        return expectedUserId.equals(consumer.consumeToken(token));
    }

    private void revokeIssuedToken(String token, Long userId) {
        try {
            StpUtil.logoutByTokenValue(token);
        } catch (RuntimeException failure) {
            log.error(
                    "刷新失败后无法撤销新签发的 Token，新 Token 可能仍有效: userId={}",
                    userId,
                    failure);
        }
    }

    /**
     * 兼容旧的用户级 Token 刷新行为。
     *
     * @param userId 当前操作涉及的用户标识。
     * @return 返回生成的新 Token。
     */
    @Override
    public String refreshToken(Long userId) {
        StpUtil.logout(userId);
        StpUtil.login(userId);
        return StpUtil.getTokenValue();
    }

    /**
     * 取当前会话 Token 的剩余有效期，供登录响应填写过期秒数。
     *
     * @return 当前 Token 剩余有效秒数，遵循 Sa-Token 的约定
     *         （如永不过期、已过期有特殊返回值）
     */
    @Override
    public long getTokenTimeout() {
        return StpUtil.getTokenTimeout();
    }

    /**
     * 判断当前请求上下文是否已通过 Sa-Token 登录。
     *
     * @return 当前上下文持有有效登录态返回 {@code true}，否则返回 {@code false}
     */
    @Override
    public boolean isFrameworkLogin() {
        return StpUtil.isLogin();
    }

    // ==================== 额外工具方法 ====================

    /** 获取当前登录用户 ID（基于 Sa-Token） */
    public Long getCurrentUserId() {
        return StpUtil.getLoginIdAsLong();
    }

    /**
     * 取当前请求会话的登录用户标识；无登录态或上下文不可用时返回 null，不抛错。
     * 供服务层校验操作主体与会话本人一致，内部无会话调用返回 null 由调用方决定口径。
     *
     * @return 会话登录用户标识，无会话时为 null
     */
    public Long currentLoginUserIdOrNull() {
        try {
            return StpUtil.isLogin() ? StpUtil.getLoginIdAsLong() : null;
        } catch (NotLoginException e) {
            // 无登录态是内部调用的正常情形，按 null 处理即可。
            log.debug("当前无登录态: {}", e.getMessage());
            return null;
        } catch (Exception e) {
            // 存储等系统故障同样按无登录态 fail-closed，但须 warn 留痕与无登录态区分。
            log.warn("取当前会话登录用户标识异常，按无登录态处理", e);
            return null;
        }
    }

    /** 获取当前 Token 值 */
    public String getCurrentToken() {
        return StpUtil.getTokenValue();
    }

    /** 缓存当前 UserContext 到 session */
    public void saveUserContextToSession(UserContext userContext) {
        StpUtil.getSession().set(SESSION_KEY_LOGIN_USER, userContext);
    }

    /** 从 session 中读取缓存的 UserContext */
    public UserContext getUserContextFromSession() {
        try {
            return (UserContext) StpUtil.getSession().get(SESSION_KEY_LOGIN_USER);
        } catch (NotLoginException e) {
            // 无会话时无缓存可读，调用方回源加载，属正常路径。
            log.debug("无会话，UserContext 无缓存: {}", e.getMessage());
            return null;
        } catch (Exception e) {
            // 存储故障或缓存类型不符：按无缓存回源（fail-safe），warn 留痕区分。
            log.warn("读取 session 中的 UserContext 异常，按无缓存处理", e);
            return null;
        }
    }

    /** 清除 session 中的 UserContext 缓存 在切换租户作用域或角色后调用，确保下次请求从数据库重新加载 */
    public void clearUserContextSession() {
        try {
            StpUtil.getSession().delete(SESSION_KEY_LOGIN_USER);
        } catch (NotLoginException e) {
            // session 已不存在则无旧上下文可残留，属正常情形。
            log.debug("无会话，无需清除 UserContext: {}", e.getMessage());
        } catch (Exception e) {
            // session 存在但清理失败：旧租户/角色上下文可能残留到下次请求，必须留痕。
            log.warn("清除 session 中的 UserContext 失败，旧上下文可能残留", e);
        }
    }
}
