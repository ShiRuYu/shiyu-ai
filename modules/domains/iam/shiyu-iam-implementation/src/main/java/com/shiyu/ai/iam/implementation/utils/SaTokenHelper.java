package com.shiyu.ai.iam.implementation.utils;

import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.stp.StpUtil;
import cn.dev33.satoken.stp.parameter.SaLoginParameter;

import com.shiyu.ai.iam.implementation.infrastructure.auth.AtomicTokenConsumer;

import com.shiyu.ai.common.foundation.auth.LoginHelper;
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
     * 执行 Sa Token 相关业务数据，并返回处理结果。
     *
     * @param userId 当前操作涉及的用户标识。
     * @return 返回 Sa Token 相关操作生成的结果数据。
     */
    @Override
    public String login(Long userId) {
        StpUtil.login(userId);
        return StpUtil.getTokenValue();
    }

    /**
     * 执行 Sa Token 相关业务数据，并返回处理结果。
     *
     * @param userId 当前操作涉及的用户标识。
     * @return 返回 Sa Token 相关操作生成的结果数据。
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
     * 查询 Sa Token 相关业务数据，并返回处理结果。
     *
     * @param token 用于完成本次业务处理的 token 参数。
     * @return 返回 Sa Token 相关操作生成的结果数据。
     */
    @Override
    public Long getUserIdByToken(String token) {
        try {
            Object loginId = StpUtil.getLoginIdByToken(token);
            if (loginId != null) {
                return Long.parseLong(loginId.toString());
            }
        } catch (Exception e) {
            log.warn(
                    "从 Token 中获取用户 ID 失败: errorType={}, errorMessageLength={}",
                    e.getClass().getSimpleName(),
                    e.getMessage() == null ? 0 : e.getMessage().length());
        }
        return null;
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
        if (userId == null || !(SaManager.getSaTokenDao() instanceof AtomicTokenConsumer)) return null;
        StpUtil.login(
                userId,
                SaLoginParameter.create()
                        .setIsConcurrent(true)
                        .setIsShare(false));
        String replacement = StpUtil.getTokenValue();
        try {
            if (consumePersistedToken(token, userId)) return replacement;
        } catch (RuntimeException failure) {
            revokeIssuedToken(replacement);
            throw failure;
        }
        revokeIssuedToken(replacement);
        return null;
    }

    private boolean consumePersistedToken(String token, Long expectedUserId) {
        Object dao = SaManager.getSaTokenDao();
        if (!(dao instanceof AtomicTokenConsumer consumer)) return false;
        return expectedUserId.equals(consumer.consumeToken(token));
    }

    private void revokeIssuedToken(String token) {
        try {
            StpUtil.logoutByTokenValue(token);
        } catch (RuntimeException failure) {
            log.warn(
                    "刷新失败后无法撤销新签发的 Token: errorType={}",
                    failure.getClass().getSimpleName());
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
     * 查询 Sa Token 相关业务数据，并返回处理结果。
     *
     * @return 返回 Sa Token 相关操作生成的结果数据。
     */
    @Override
    public long getTokenTimeout() {
        return StpUtil.getTokenTimeout();
    }

    /**
     * 校验或判断 Sa Token 相关业务数据，并返回处理结果。
     *
     * @return 返回本次条件判断是否成立。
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
        } catch (Exception e) {
            return null;
        }
    }

    /** 清除 session 中的 UserContext 缓存 在切换租户作用域或角色后调用，确保下次请求从数据库重新加载 */
    public void clearUserContextSession() {
        try {
            StpUtil.getSession().delete(SESSION_KEY_LOGIN_USER);
        } catch (Exception e) {
            // session 可能已过期，忽略
        }
    }
}
