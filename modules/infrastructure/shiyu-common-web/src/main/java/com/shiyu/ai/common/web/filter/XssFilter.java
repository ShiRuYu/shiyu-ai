package com.shiyu.ai.common.web.filter;

import com.shiyu.ai.common.foundation.CharConstants;

import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * XSS 过滤入口：除配置排除的路径外，把每个请求套上
 * {@link XssHttpServletRequestWrapper}，使参数、请求头与 JSON 请求体在被读取时
 * 先去除 HTML 标签。不按请求方法放行，GET 查询参数同样过滤。
 *
 * <p>基于 {@link OncePerRequestFilter}，同一请求内只包装一次，避免 forward/include
 * 嵌套 dispatch 时重复包装（重复净化且请求体流已被消费）。
 *
 * <p>dispatch 语义：ASYNC dispatch 不再过滤——异步重派发拿到的是初次 dispatch
 * 已包装的请求，再套一层只会重复净化并重读已消费的请求体；ERROR dispatch
 * 则继续过滤——错误派发拿到的是容器原始请求（初次包装不随错误派发传递），
 * 错误页若反射参数仍需净化，嵌套错误派发（初次过滤尚未退出）由
 * {@link OncePerRequestFilter} 的已过滤标记跳过、沿用现有包装。
 * 注册侧须把 ERROR 加入 dispatcher types 本语义才生效（自动装配已加入）。
 */
public class XssFilter extends OncePerRequestFilter {

    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    /** 免过滤的 Ant 路径模式清单，可编程添加，也可经初始化参数 {@code excludes} 配置。 */
    public List<String> excludes = new ArrayList<>();

    /** JSON 请求体字节上限，传给 {@link XssHttpServletRequestWrapper}。 */
    private long maxBodyBytes = RequestBodySupport.DEFAULT_MAX_BODY_BYTES;

    /** 以默认请求体上限（10 MiB）构造。 */
    public XssFilter() {}

    /**
     * 以指定请求体上限构造。
     *
     * @param maxBodyBytes JSON 请求体字节上限，必须为正
     * @throws IllegalArgumentException 上限非正或过大时抛出
     */
    public XssFilter(long maxBodyBytes) {
        this.maxBodyBytes = RequestBodySupport.validateMaxBodyBytes(maxBodyBytes);
    }

    /**
     * @return JSON 请求体字节上限
     */
    public long getMaxBodyBytes() {
        return maxBodyBytes;
    }

    /**
     * 设置 JSON 请求体字节上限；同时是初始化参数 {@code maxBodyBytes} 的绑定入口
     * （{@code GenericFilterBean} 在 {@link #initFilterBean()} 前按 bean 属性绑定初始化参数）。
     *
     * @param maxBodyBytes JSON 请求体字节上限，必须为正
     * @throws IllegalArgumentException 上限非正或过大时抛出
     */
    public void setMaxBodyBytes(long maxBodyBytes) {
        this.maxBodyBytes = RequestBodySupport.validateMaxBodyBytes(maxBodyBytes);
    }

    /**
     * 读取初始化参数 {@code excludes}（逗号分隔的 Ant 路径模式）并入免过滤清单：
     * 与编程添加的模式取并集并去重、去首尾空格、丢弃空项，重复 init 不累积。
     *
     * @throws ServletException 初始化失败时抛出（本实现不抛）
     */
    @Override
    protected void initFilterBean() throws ServletException {
        FilterConfig filterConfig = getFilterConfig();
        String tempExcludes =
                filterConfig == null ? null : filterConfig.getInitParameter("excludes");
        LinkedHashSet<String> merged = new LinkedHashSet<>();
        if (excludes != null) {
            excludes.forEach(pattern -> addPattern(merged, pattern));
        }
        if (tempExcludes != null) {
            for (String pattern : tempExcludes.split(CharConstants.COMMA)) {
                addPattern(merged, pattern);
            }
        }
        excludes = new ArrayList<>(merged);
    }

    private static void addPattern(LinkedHashSet<String> patterns, String pattern) {
        if (pattern != null && !pattern.isBlank()) {
            patterns.add(pattern.trim());
        }
    }

    /**
     * 请求路径命中排除清单时原样放行；否则包装为 XSS 过滤请求后放行。
     *
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应
     * @param filterChain 过滤器链
     */
    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        if (handleExcludeURL(request)) {
            filterChain.doFilter(request, response);
            return;
        }
        filterChain.doFilter(new XssHttpServletRequestWrapper(request, maxBodyBytes), response);
    }

    /**
     * ASYNC dispatch 不重复过滤：异步重派发沿用初次 dispatch 的包装请求，
     * 再包装会重复净化并重读已消费的请求体。
     *
     * @return 恒为 {@code true}
     */
    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return true;
    }

    /**
     * ERROR dispatch 继续过滤：错误派发拿到的是未包装的容器原始请求，
     * 错误处理若反射参数/请求头仍需净化；嵌套错误派发由已过滤标记跳过。
     *
     * @return 恒为 {@code false}
     */
    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    /**
     * 排除配置的 URL 才放行。
     *
     * <p>旧实现对 GET/DELETE 请求一律放行，但反射型 XSS 的典型入口正是 GET 查询参数，
     * 因此不再按请求方法放行；不需要过滤的路径请用 {@code xss.excludes} 配置。
     */
    private boolean handleExcludeURL(HttpServletRequest request) {
        String url = request.getServletPath() == null ? "" : request.getServletPath();
        return excludes != null
                && excludes.stream().anyMatch(pattern -> pathMatcher.match(pattern, url));
    }
}
