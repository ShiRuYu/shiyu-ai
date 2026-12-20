package com.shiyu.ai.common.web.config;

import java.util.Collection;

/**
 * 业务模块贡献免登录路径的扩展点：Web 层汇总全部贡献者的路径，与应用内建白名单
 * 合并去重后共同供 Servlet 认证过滤器和 MVC 用户上下文拦截器使用，模块无需改 Web 配置。
 */
public interface WebPublicPathContributor {

    /**
     * 本模块需要免登录访问的路径模式（如 {@code /api/xxx/public/**}）。
     *
     * @return 路径模式集合；没有免登录路径时返回空集合
     */
    Collection<String> publicPathPatterns();
}
