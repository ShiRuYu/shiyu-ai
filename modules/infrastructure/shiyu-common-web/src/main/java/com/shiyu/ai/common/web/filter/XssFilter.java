package com.shiyu.ai.common.web.filter;

import com.shiyu.ai.common.foundation.CharConstants;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.commons.lang3.StringUtils;
import org.springframework.util.AntPathMatcher;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * XSS 过滤入口：除配置排除的路径外，把每个请求套上
 * {@link XssHttpServletRequestWrapper}，使参数、请求头与 JSON 请求体在被读取时
 * 先去除 HTML 标签。不按请求方法放行，GET 查询参数同样过滤。
 */
public class XssFilter implements Filter {

    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    public List<String> excludes = new ArrayList<>();

    /**
     * 读取初始化参数 {@code excludes}（逗号分隔的 Ant 路径模式）作为免过滤路径清单。
     *
     * @param filterConfig 容器传入的过滤器配置
     */
    @Override
    public void init(FilterConfig filterConfig) throws ServletException {
        String tempExcludes = filterConfig.getInitParameter("excludes");
        if (StringUtils.isNotEmpty(tempExcludes)) {
            String[] url = tempExcludes.split(CharConstants.COMMA);
            for (int i = 0; url != null && i < url.length; i++) {
                excludes.add(url[i]);
            }
        }
    }

    /**
     * 请求路径命中排除清单时原样放行；否则包装为 XSS 过滤请求后放行。
     *
     * @param request 当前请求（须为 HTTP 请求）
     * @param response 当前响应
     * @param chain 过滤器链
     */
    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest req = (HttpServletRequest) request;
        HttpServletResponse resp = (HttpServletResponse) response;
        if (handleExcludeURL(req, resp)) {
            chain.doFilter(request, response);
            return;
        }
        XssHttpServletRequestWrapper xssRequest =
                new XssHttpServletRequestWrapper((HttpServletRequest) request);
        chain.doFilter(xssRequest, response);
    }

    /**
     * 排除配置的 URL 才放行。
     *
     * <p>旧实现对 GET/DELETE 请求一律放行，但反射型 XSS 的典型入口正是 GET 查询参数，
     * 因此不再按请求方法放行；不需要过滤的路径请用 {@code xss.excludes} 配置。
     */
    private boolean handleExcludeURL(HttpServletRequest request, HttpServletResponse response) {
        String url = request.getServletPath();
        return excludes.stream().anyMatch(pattern -> pathMatcher.match(pattern, url));
    }

    /** 无资源需要释放，空实现。 */
    @Override
    public void destroy() {}
}
