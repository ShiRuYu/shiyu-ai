package com.shiyu.ai.iam.implementation.application.session;

import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;

import lombok.extern.slf4j.Slf4j;

/**
 * 会话用例：刷新（轮换）单个 Token 与注销单个 Token。两者都只作用于
 * 传入的那一个 Token，不影响同一用户的其他会话；Token 无效或处理
 * 异常时只记录日志、不向调用方抛错。
 */
@Slf4j
public final class AuthSessionUseCase {

    /** Token 轮换与单 Token 注销的会话入口。 */
    private final SaTokenHelper saTokenHelper;

    /**
     * 组装会话刷新与注销用例的协作依赖。
     *
     * @param saTokenHelper Token 轮换与单 Token 注销的会话入口。
     */
    public AuthSessionUseCase(SaTokenHelper saTokenHelper) {
        this.saTokenHelper = saTokenHelper;
    }
    /**
     * 轮换 Token：旧 Token 有效时签发新 Token 并使旧 Token 失效。
     *
     * @param oldToken 当前持有的旧 Token
     * @return 新 Token；旧 Token 无效或刷新异常时返回 {@code null}
     */
    public String refreshToken(String oldToken) {
        log.info("刷新Token");
        try {
            String newAccessToken = saTokenHelper.refreshToken(oldToken);
            if (newAccessToken == null) {
                log.warn("无效的access token");
                return null;
            }
            log.info("刷新Token成功");
            return newAccessToken;
        } catch (Exception e) {
            log.error(
                    "刷新Token异常: errorType={}, errorMessageLength={}",
                    e.getClass().getSimpleName(),
                    valueLength(e.getMessage()));
            return null;
        }
    }

    /**
     * 注销指定 Token 对应的会话，不影响该用户的其他 Token。
     * Token 无效或注销异常时仅记录日志，不抛错。
     *
     * @param token 要注销的 Token
     */
    public void logout(String token) {
        log.info("注销退出");
        try {
            Long userId = saTokenHelper.getUserIdByToken(token);
            if (userId != null) {
                saTokenHelper.logoutToken(token);
                log.info("退出登录成功, userIdPresent={}", userId > 0);
            } else {
                log.warn("无效的token, 注销失败");
            }
        } catch (Exception e) {
            log.error(
                    "注销异常: errorType={}, errorMessageLength={}",
                    e.getClass().getSimpleName(),
                    valueLength(e.getMessage()));
        }
    }

    private static int valueLength(String value) {
        return value == null ? 0 : value.length();
    }
}
