package com.shiyu.ai.common.foundation.auth;

/**
 * 登录会话抽象：签发/刷新/注销 Token 并从 Token 反查用户，具体认证框架由实现类适配。
 *
 * <p>区分用户级操作（影响该用户全部会话）与单 Token 操作（只影响该会话）。
 */
public abstract class LoginHelper {

    /** 执行登录（生成 Token） */
    public abstract String login(Long userId);

    /** 执行登录并踢掉旧会话（单设备登录） */
    public abstract String loginWithKickout(Long userId);

    /** 登出（使 Token 失效） */
    public abstract void logout(Long userId);

    /** 从 Token 中获取用户 ID */
    public abstract Long getUserIdByToken(String token);

    /** 登出单个 Token，不影响同一用户的其他会话。 */
    public abstract void logoutToken(String token);

    /** 刷新单个 Token，不影响同一用户的其他会话。 */
    public abstract String refreshToken(String token);

    /** 旧式用户级刷新接口，保留给兼容实现。 */
    public abstract String refreshToken(Long userId);

    /** 获取 Token 过期时间（秒） */
    public abstract long getTokenTimeout();

    /** 检查是否已登录（基于认证框架） */
    public abstract boolean isFrameworkLogin();

    /**
     * 由 Token 反查其登录态当前操作租户，供无请求上下文的长连接（如 WebSocket
     * 握手时以 token 参数传入）在连接时绑定租户作用域。
     *
     * <p>默认实现不支持反查并返回 {@code null}；调用方必须把 {@code null}
     * 按无法解析租户 fail-closed 处理（拒绝连接或不推送），不得退化为全量广播。
     *
     * @param token 待反查的 Token
     * @return Token 登录态的当前操作租户标识；Token 无效、登录上下文尚未建立
     *         或实现不支持反查时返回 {@code null}
     */
    public Long getTenantIdByToken(String token) {
        return null;
    }
}
