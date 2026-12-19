package com.shiyu.ai.iam.implementation.application.session;

import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;

import lombok.extern.slf4j.Slf4j;

/**
 * 定义 认证 Session 相关用例的输入、授权和业务结果。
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
     * 执行 认证 Session 相关业务数据，并返回处理结果。
     *
     * @param oldToken 用于完成本次业务处理的 oldToken 参数。
     * @return 返回 认证 Session 相关操作生成的结果数据。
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
     * 执行 认证 Session 相关业务操作，并维护必要的状态和协作关系。
     *
     * @param token 用于完成本次业务处理的 token 参数。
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
