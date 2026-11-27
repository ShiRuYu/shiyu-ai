package com.shiyu.ai.common.web.filter;

import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HtmlUtil;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import org.apache.commons.lang3.Strings;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 承载 Xss Http Servlet Request Wrapper 所属 Web 能力的请求适配和边界处理。
 *
 * <p>所有可能携带用户输入的读入口（参数、请求体、请求头）统一做 XSS 过滤：
 * 只重写 {@code getParameterValues} 会被绕过——{@code HttpServletRequestWrapper} 的
 * {@code getParameter}/{@code getParameterMap}/{@code getHeader}/{@code getHeaders}
 * 默认实现直接委托给被包装的原始请求，不经过本类的 {@code getParameterValues}。
 */
public class XssHttpServletRequestWrapper extends HttpServletRequestWrapper {
    /**
     * 处理xsshttpservlet请求wrapper。
     *
     * @param request 请求对象。
     *
     * @return 处理结果。
     */
    public XssHttpServletRequestWrapper(HttpServletRequest request) {
        super(request);
    }

    /** 用模块现有的过滤实现净化单个值：去 HTML 标签并过滤前后空格。 */
    private static String clean(String value) {
        return value == null ? null : HtmlUtil.cleanHtmlTag(value).trim();
    }

    private static String[] cleanValues(String[] values) {
        if (values == null) {
            return null;
        }
        String[] cleaned = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            // 防xss攻击和过滤前后空格
            cleaned[i] = clean(values[i]);
        }
        return cleaned;
    }

    /**
     * 查询 Xss Http Servlet Request Wrapper 相关业务数据，并返回处理结果。
     *
     * @param name 用于定位或筛选目标业务对象的业务值。
     * @return 返回 Xss Http Servlet Request Wrapper 相关操作生成的结果数据。
     */
    @Override
    public String getParameter(String name) {
        String[] values = getParameterValues(name);
        return values == null || values.length == 0 ? null : values[0];
    }

    /**
     * 查询 Xss Http Servlet Request Wrapper 相关业务数据，并返回处理结果。
     *
     * @param name 用于定位或筛选目标业务对象的业务值。
     * @return 返回 Xss Http Servlet Request Wrapper 相关操作生成的结果数据。
     */
    @Override
    public String[] getParameterValues(String name) {
        return cleanValues(super.getParameterValues(name));
    }

    /**
     * 查询 Xss Http Servlet Request Wrapper 相关业务数据，并返回处理结果。
     *
     * @return 返回 Xss Http Servlet Request Wrapper 相关操作生成的结果数据。
     */
    @Override
    public Map<String, String[]> getParameterMap() {
        Map<String, String[]> original = super.getParameterMap();
        if (original == null) {
            return null;
        }
        Map<String, String[]> cleaned = new LinkedHashMap<>(original.size());
        original.forEach((key, values) -> cleaned.put(key, cleanValues(values)));
        return cleaned;
    }

    /**
     * 查询 Xss Http Servlet Request Wrapper 相关业务数据，并返回处理结果。
     *
     * @param name 用于定位或筛选目标业务对象的业务值。
     * @return 返回 Xss Http Servlet Request Wrapper 相关操作生成的结果数据。
     */
    @Override
    public String getHeader(String name) {
        return clean(super.getHeader(name));
    }

    /**
     * 查询 Xss Http Servlet Request Wrapper 相关业务数据，并返回处理结果。
     *
     * @param name 用于定位或筛选目标业务对象的业务值。
     * @return 返回 Xss Http Servlet Request Wrapper 相关操作生成的结果数据。
     */
    @Override
    public Enumeration<String> getHeaders(String name) {
        return Collections.enumeration(Arrays.asList(cleanValues(toArray(super.getHeaders(name)))));
    }

    private static String[] toArray(Enumeration<String> headers) {
        if (headers == null) {
            return null;
        }
        List<String> values = new ArrayList<>();
        while (headers.hasMoreElements()) {
            values.add(headers.nextElement());
        }
        return values.toArray(new String[0]);
    }

    /**
     * 查询 Xss Http Servlet Request Wrapper 相关业务数据，并返回处理结果。
     *
     * @return 返回 Xss Http Servlet Request Wrapper 相关操作生成的结果数据。
     */
    @Override
    public ServletInputStream getInputStream() throws IOException {
        // 非json类型，直接返回
        if (!isJsonRequest()) {
            return super.getInputStream();
        }

        // 为空，直接返回
        String json =
                StrUtil.str(
                        IoUtil.readBytes(super.getInputStream(), false), StandardCharsets.UTF_8);
        if (json == null || json.isEmpty()) {
            return super.getInputStream();
        }

        // xss过滤
        json = HtmlUtil.cleanHtmlTag(json).trim();
        byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);
        final ByteArrayInputStream bis = IoUtil.toStream(jsonBytes);
        return new ServletInputStream() {
            /**
             * {@code isFinished} 校验当前操作的输入或状态是否满足约束。
             *
             * @return 返回当前操作产生的结果。
             */
            @Override
            public boolean isFinished() {
                return true;
            }

            /**
             * {@code isReady} 校验当前操作的输入或状态是否满足约束。
             *
             * @return 返回当前操作产生的结果。
             */
            @Override
            public boolean isReady() {
                return true;
            }

            /**
             * {@code available} 执行当前类型定义的业务操作。
             *
             * @return 返回当前操作产生的结果。
             */
            @Override
            public int available() throws IOException {
                return jsonBytes.length;
            }

            /**
             * {@code setReadListener} 写入或更新当前模块中的业务数据。
             *
             * @param readListener 参数值，用于执行当前操作。
             */
            @Override
            public void setReadListener(ReadListener readListener) {}

            /**
             * {@code read} 执行当前类型定义的业务操作。
             *
             * @return 返回当前操作产生的结果。
             */
            @Override
            public int read() throws IOException {
                return bis.read();
            }
        };
    }

    /** 是否是Json请求 */
    public boolean isJsonRequest() {
        String header = super.getHeader(HttpHeaders.CONTENT_TYPE);
        return Strings.CI.startsWith(header, MediaType.APPLICATION_JSON_VALUE);
    }
}
