package com.shiyu.ai.common.web.filter;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;

import org.apache.commons.lang3.Strings;
import org.springframework.http.MediaType;

import java.io.IOException;

/**
 * 让 JSON 请求体可重复读取的过滤器：仅对 {@code Content-Type} 为 JSON 的非静态资源
 * 请求套 {@link RepeatedlyRequestWrapper} 预读请求体，下游拦截器与控制器可各读一遍；
 * 其他请求原样放行。
 */
public class RepeatableFilter implements Filter {
    /**
     * 无初始化配置，空实现。
     *
     * @param filterConfig 容器传入的过滤器配置，未使用
     */
    @Override
    public void init(FilterConfig filterConfig) throws ServletException {}

    /**
     * 静态资源请求（按 URI 后缀判定）与非 JSON 请求直接放行；JSON 请求包装为
     * 可重复读请求体的 {@link RepeatedlyRequestWrapper} 后再放行。
     *
     * @param request 当前请求
     * @param response 当前响应，包装时用于设置 UTF-8 编码
     * @param chain 过滤器链
     */
    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        ServletRequest requestWrapper = null;
        if (request instanceof HttpServletRequest httpServletRequest) {
            String requestUri = httpServletRequest.getRequestURI();
            // 排除静态资源请求，避免对这些请求进行包装
            if (isStaticResourceRequest(requestUri)) {
                chain.doFilter(request, response);
                return;
            }
            // 只对Content-Type为JSON的请求进行包装
            if (Strings.CI.startsWith(request.getContentType(), MediaType.APPLICATION_JSON_VALUE)) {
                requestWrapper = new RepeatedlyRequestWrapper(httpServletRequest, response);
            }
        }
        if (null == requestWrapper) {
            chain.doFilter(request, response);
        } else {
            chain.doFilter(requestWrapper, response);
        }
    }

    /** 无资源需要释放，空实现。 */
    @Override
    public void destroy() {}

    /**
     * 按 URI 后缀判断是否为静态资源（样式、脚本、图片、字体、source map 等）。
     *
     * @param requestUri 请求 URI
     * @return 后缀命中静态资源清单时为 {@code true}
     */
    private boolean isStaticResourceRequest(String requestUri) {
        return requestUri.endsWith("/favicon.ico")
                || requestUri.endsWith(".css")
                || requestUri.endsWith(".js")
                || requestUri.endsWith(".png")
                || requestUri.endsWith(".jpg")
                || requestUri.endsWith(".jpeg")
                || requestUri.endsWith(".gif")
                || requestUri.endsWith(".bmp")
                || requestUri.endsWith(".svg")
                || requestUri.endsWith(".ico")
                || requestUri.endsWith(".woff")
                || requestUri.endsWith(".woff2")
                || requestUri.endsWith(".ttf")
                || requestUri.endsWith(".eot")
                || requestUri.endsWith(".otf")
                || requestUri.endsWith(".map");
    }
}
