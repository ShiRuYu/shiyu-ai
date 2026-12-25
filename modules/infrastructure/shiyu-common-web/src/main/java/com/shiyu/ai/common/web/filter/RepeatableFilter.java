package com.shiyu.ai.common.web.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import lombok.extern.slf4j.Slf4j;

import org.apache.commons.lang3.Strings;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 让 JSON 请求体可重复读取的过滤器：仅对 {@code Content-Type} 为 JSON 的非静态资源
 * 请求套 {@link RepeatedlyRequestWrapper} 预读请求体，下游拦截器与控制器可各读一遍；
 * 其他请求原样放行。请求体超过上限时直接以 413 拒绝，不进入下游。
 *
 * <p>基于 {@link OncePerRequestFilter}，同一请求内只包装一次；ASYNC/ERROR dispatch
 * 均不重复过滤——异步重派发沿用初次 dispatch 已预读的包装请求，错误派发时原始
 * 请求体已被消费、再预读只能得到空体，包装反而掩盖真实状态。
 */
@Slf4j
public class RepeatableFilter extends OncePerRequestFilter {

    /** JSON 请求体字节上限，传给 {@link RepeatedlyRequestWrapper}。 */
    private long maxBodyBytes = RequestBodySupport.DEFAULT_MAX_BODY_BYTES;

    /** 以默认请求体上限（10 MiB）构造。 */
    public RepeatableFilter() {}

    /**
     * 以指定请求体上限构造。
     *
     * @param maxBodyBytes JSON 请求体字节上限，必须为正
     * @throws IllegalArgumentException 上限非正或过大时抛出
     */
    public RepeatableFilter(long maxBodyBytes) {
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
     * （{@code GenericFilterBean} 按 bean 属性绑定初始化参数，注册侧配置 init-param 即可调整，
     * 无需改本类）。
     *
     * @param maxBodyBytes JSON 请求体字节上限，必须为正
     * @throws IllegalArgumentException 上限非正或过大时抛出
     */
    public void setMaxBodyBytes(long maxBodyBytes) {
        this.maxBodyBytes = RequestBodySupport.validateMaxBodyBytes(maxBodyBytes);
    }

    /**
     * 静态资源请求（按 URI 后缀判定）与非 JSON 请求直接放行；JSON 请求包装为
     * 可重复读请求体的 {@link RepeatedlyRequestWrapper} 后再放行，超限以 413 拒绝。
     *
     * @param request 当前 HTTP 请求
     * @param response 当前 HTTP 响应，包装时用于设置 UTF-8 编码、超限时写 413
     * @param filterChain 过滤器链
     */
    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        // 排除静态资源请求，避免对这些请求进行包装
        if (isStaticResourceRequest(request.getRequestURI())) {
            filterChain.doFilter(request, response);
            return;
        }
        // 只对Content-Type为JSON的请求进行包装
        if (!Strings.CI.startsWith(request.getContentType(), MediaType.APPLICATION_JSON_VALUE)) {
            filterChain.doFilter(request, response);
            return;
        }
        RepeatedlyRequestWrapper requestWrapper;
        try {
            requestWrapper = new RepeatedlyRequestWrapper(request, response, maxBodyBytes);
        } catch (RequestBodyTooLargeException e) {
            // 过滤器在 DispatcherServlet 之前，异常抛给容器只会变 500；
            // 在此直接写 413，语义与全局异常处理器的 413 映射一致。
            log.warn(
                    "请求体超过上限被拒绝: method={}, uri={}, maxBodyBytes={}",
                    request.getMethod(),
                    request.getRequestURI(),
                    e.getMaxBodyBytes());
            response.sendError(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE, "请求体过大");
            return;
        }
        filterChain.doFilter(requestWrapper, response);
    }

    /**
     * ASYNC dispatch 不重复过滤：异步重派发沿用初次 dispatch 已预读的包装请求。
     *
     * @return 恒为 {@code true}
     */
    @Override
    protected boolean shouldNotFilterAsyncDispatch() {
        return true;
    }

    /**
     * ERROR dispatch 不重复过滤：原始请求体已被消费，再预读只能得到空体。
     *
     * @return 恒为 {@code true}
     */
    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return true;
    }

    /**
     * 按 URI 后缀判断是否为静态资源（样式、脚本、图片、字体、source map 等）。
     *
     * @param requestUri 请求 URI，可为 null
     * @return 后缀命中静态资源清单时为 {@code true}
     */
    private boolean isStaticResourceRequest(String requestUri) {
        return requestUri != null
                && (requestUri.endsWith("/favicon.ico")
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
                        || requestUri.endsWith(".map"));
    }
}
