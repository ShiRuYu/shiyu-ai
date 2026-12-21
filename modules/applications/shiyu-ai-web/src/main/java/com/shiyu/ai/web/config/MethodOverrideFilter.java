package com.shiyu.ai.web.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 方法覆盖过滤器：魔搭等网关拦截 DELETE，前端改以 POST +
 * {@code X-HTTP-Method-Override: DELETE} 发送，本过滤器在进入
 * DispatcherServlet 前把请求方法还原为 DELETE，使控制器映射与
 * 权限注解按 DELETE 匹配。
 *
 * <p>Spring 自带 {@code HiddenHttpMethodFilter} 只识别 {@code _method}
 * 请求参数、不识别该请求头，故需自定义。仅允许 POST 覆盖为 DELETE，
 * 其余组合原样透传，避免任意方法伪造。
 */
public class MethodOverrideFilter extends OncePerRequestFilter {

    /** 前端发送的方法覆盖请求头名。 */
    static final String OVERRIDE_HEADER = "X-HTTP-Method-Override";

    /**
     * POST 且覆盖头为 DELETE 时包装请求使 {@code getMethod()} 返回 DELETE，
     * 其余请求原样放行。
     *
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应
     * @param filterChain 后续过滤器链
     * @throws ServletException 下游过滤器或 Servlet 抛出的异常
     * @throws IOException 下游读写异常
     */
    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String override = request.getHeader(OVERRIDE_HEADER);
        if ("POST".equalsIgnoreCase(request.getMethod())
                && override != null
                && "DELETE".equalsIgnoreCase(override.trim())) {
            filterChain.doFilter(
                    new HttpServletRequestWrapper(request) {
                        @Override
                        public String getMethod() {
                            return "DELETE";
                        }
                    },
                    response);
            return;
        }
        filterChain.doFilter(request, response);
    }
}
