package com.shiyu.ai.web.interceptor;

import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.foundation.enums.UserTypeEnum;
import com.shiyu.ai.common.web.auth.ClientIpResolver;
import com.shiyu.ai.iam.implementation.utils.SaTokenHelper;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 组装用户上下文的展示字段：新建上下文的初始字段，以及缓存上下文每次请求
 * 都要刷新的字段（token / IP / 浏览器 / 操作系统）。
 *
 * <p>只负责字段组装，不做任何租户 / 角色 / 委派校验。
 */
public final class UserContextAssembler {

    private final ClientIpResolver clientIpResolver;
    private final SaTokenHelper saTokenHelper;

    /**
     * 组装用户上下文展示字段的协作依赖。
     *
     * @param clientIpResolver 客户端 IP 解析器。
     * @param saTokenHelper 当前 Token 与过期时间的会话入口。
     */
    public UserContextAssembler(ClientIpResolver clientIpResolver, SaTokenHelper saTokenHelper) {
        this.clientIpResolver = clientIpResolver;
        this.saTokenHelper = saTokenHelper;
    }

    /** 新建一个用户上下文（重载路径用）：身份字段之外的初始字段。 */
    public UserContext newContext(Long userId, HttpServletRequest request) {
        UserContext userContext = new UserContext();
        userContext.setUserId(userId);
        userContext.setToken(saTokenHelper.getCurrentToken());
        userContext.setUserType(UserTypeEnum.SYS_USER);
        userContext.setLoginTime(System.currentTimeMillis());
        userContext.setExpireTime(saTokenHelper.getTokenTimeout());
        applyRequestFields(userContext, request);
        return userContext;
    }

    /** 刷新缓存上下文每次请求都要更新的字段（缓存路径用）。 */
    public void refreshCached(UserContext userContext, HttpServletRequest request) {
        userContext.setToken(saTokenHelper.getCurrentToken());
        applyRequestFields(userContext, request);
    }

    private void applyRequestFields(UserContext userContext, HttpServletRequest request) {
        userContext.setIpaddr(clientIpResolver.currentClientIp());
        String ua = request.getHeader("User-Agent");
        if (ua != null) {
            userContext.setBrowser(UserAgentParser.browser(ua));
            userContext.setOs(UserAgentParser.os(ua));
        }
    }
}
