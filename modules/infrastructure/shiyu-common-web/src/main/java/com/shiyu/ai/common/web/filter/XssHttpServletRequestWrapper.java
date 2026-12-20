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
 * 读取时净化用户输入的请求包装：参数、请求头与 JSON 请求体在返回前去除 HTML 标签
 * 并去掉首尾空格，下游拿到的是已过滤的值。
 *
 * <p>所有可能携带用户输入的读入口（参数、请求体、请求头）统一做 XSS 过滤：
 * 只重写 {@code getParameterValues} 会被绕过——{@code HttpServletRequestWrapper} 的
 * {@code getParameter}/{@code getParameterMap}/{@code getHeader}/{@code getHeaders}
 * 默认实现直接委托给被包装的原始请求，不经过本类的 {@code getParameterValues}。
 */
public class XssHttpServletRequestWrapper extends HttpServletRequestWrapper {
    /**
     * 包装原始请求；净化发生在各读方法被调用时，构造时不预读请求体。
     *
     * @param request 被包装的原始请求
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
     * 取净化后的第一个参数值（经 {@link #getParameterValues(String)} 净化）。
     *
     * @param name 参数名
     * @return 净化后的参数值；参数不存在时为 {@code null}
     */
    @Override
    public String getParameter(String name) {
        String[] values = getParameterValues(name);
        return values == null || values.length == 0 ? null : values[0];
    }

    /**
     * 取全部参数值并逐个净化（去 HTML 标签、去首尾空格）。
     *
     * @param name 参数名
     * @return 净化后的参数值数组；参数不存在时为 {@code null}
     */
    @Override
    public String[] getParameterValues(String name) {
        return cleanValues(super.getParameterValues(name));
    }

    /**
     * 复制全部参数到新 Map 并逐个净化值，键名不净化、原 Map 不被修改。
     *
     * @return 净化后的参数 Map；原始参数 Map 为 {@code null} 时返回 {@code null}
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
     * 取请求头并净化（去 HTML 标签、去首尾空格）。
     *
     * @param name 请求头名
     * @return 净化后的请求头值；请求头不存在时为 {@code null}
     */
    @Override
    public String getHeader(String name) {
        return clean(super.getHeader(name));
    }

    /**
     * 取同名请求头的全部值并逐个净化。
     *
     * @param name 请求头名
     * @return 净化后的请求头值枚举；无此请求头时为空枚举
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
     * JSON 请求时读完整请求体、去除其中的 HTML 标签后以新流返回（原流被消费，
     * 只能读一次）；非 JSON 或请求体为空时直接返回原始流、不做净化。
     *
     * @return 净化后 JSON 请求体的流，或原始请求流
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
             * 净化后请求体全部读完（无剩余字节）时返回 {@code true}。
             *
             * @return 已读完时为 {@code true}
             */
            @Override
            public boolean isFinished() {
                return bis.available() == 0;
            }

            /**
             * 固定返回 {@code true}：请求体已在内存中，可立即同步读取。
             *
             * @return 恒为 {@code true}
             */
            @Override
            public boolean isReady() {
                return true;
            }

            /**
             * 返回净化后请求体的剩余未读字节数，随读取进度递减。
             *
             * @return 剩余未读字节数
             */
            @Override
            public int available() throws IOException {
                return bis.available();
            }

            /**
             * 空实现：不支持异步读取，监听器不会被回调。
             *
             * @param readListener 异步读监听器，被忽略
             */
            @Override
            public void setReadListener(ReadListener readListener) {}

            /**
             * 读净化后请求体的下一个字节。
             *
             * @return 字节值（0-255）；读完时返回 -1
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
