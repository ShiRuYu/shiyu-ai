package com.shiyu.ai.common.web.filter;

import cn.hutool.http.HtmlUtil;

import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import org.apache.commons.lang3.Strings;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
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
 * {@code getReader} 同理必须重写，否则经字符流读到的 JSON 体绕过净化。
 *
 * <p>JSON 请求体首次读取时限额读入内存并净化、缓存结果，之后每次取流都返回
 * 同一份净化后字节的新流（可重复读）；原始体超过上限（默认 10 MiB）抛
 * {@link RequestBodyTooLargeException}（413 语义），且失败被缓存、重试仍抛同一异常，
 * 不会因原流已被消费而静默返回空体。非 JSON 请求体不缓冲、不净化，原样透传。
 */
public class XssHttpServletRequestWrapper extends HttpServletRequestWrapper {

    /** JSON 原始请求体字节上限，净化前计量。 */
    private final long maxBodyBytes;

    /** 净化后的 JSON 请求体缓存；null 表示尚未读取。 */
    private volatile byte[] cleanedBody;

    /** 首次读取 JSON 请求体的失败缓存；非 null 时后续取流重抛同一异常。 */
    private volatile IOException bodyReadFailure;

    /**
     * 以默认上限包装原始请求；净化发生在各读方法被调用时，构造时不预读请求体。
     *
     * @param request 被包装的原始请求
     */
    public XssHttpServletRequestWrapper(HttpServletRequest request) {
        this(request, RequestBodySupport.DEFAULT_MAX_BODY_BYTES);
    }

    /**
     * 包装原始请求并指定 JSON 请求体上限；净化发生在各读方法被调用时，构造时不预读请求体。
     *
     * @param request 被包装的原始请求
     * @param maxBodyBytes JSON 原始请求体字节上限，必须为正
     * @throws IllegalArgumentException 上限非正或过大时抛出
     */
    public XssHttpServletRequestWrapper(HttpServletRequest request, long maxBodyBytes) {
        super(request);
        this.maxBodyBytes = RequestBodySupport.validateMaxBodyBytes(maxBodyBytes);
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
     * JSON 请求时返回净化后请求体的新流（首次调用限额读完原始体并净化缓存，
     * 后续调用基于缓存重读）；非 JSON 请求直接返回原始流、不做净化不缓冲。
     *
     * @return 净化后 JSON 请求体的流，或原始请求流
     * @throws RequestBodyTooLargeException JSON 原始请求体超过上限时抛出（413 语义）
     * @throws IOException 读取原始请求体失败时抛出
     */
    @Override
    public ServletInputStream getInputStream() throws IOException {
        // 非json类型，直接返回
        if (!isJsonRequest()) {
            return super.getInputStream();
        }
        return RequestBodySupport.byteArrayStream(cleanedJsonBody());
    }

    /**
     * 基于 {@link #getInputStream()} 新建字符流，JSON 体同样先净化；
     * 字符集取请求 encoding，为空或不支持时回退 UTF-8，不用平台默认字符集。
     *
     * @return 读取请求体的新 {@link BufferedReader}
     * @throws RequestBodyTooLargeException JSON 原始请求体超过上限时抛出（413 语义）
     * @throws IOException 读取原始请求体失败时抛出
     */
    @Override
    public BufferedReader getReader() throws IOException {
        return new BufferedReader(
                new InputStreamReader(
                        getInputStream(),
                        RequestBodySupport.resolveCharset(getCharacterEncoding())));
    }

    /**
     * 读净化后的 JSON 请求体：首次调用按声明长度预检、限额读取、按请求字符集
     * 解码净化后以同一字符集编码缓存；空体缓存为空字节（不再二次取原始流）。
     */
    private byte[] cleanedJsonBody() throws IOException {
        byte[] cached = cleanedBody;
        if (cached != null) {
            return cached;
        }
        IOException failure = bodyReadFailure;
        if (failure != null) {
            throw failure;
        }
        synchronized (this) {
            if (cleanedBody != null) {
                return cleanedBody;
            }
            if (bodyReadFailure != null) {
                throw bodyReadFailure;
            }
            try {
                // 声明长度已超限时不必再读网络流；无声明（chunked）靠流式累计限额兜底。
                if (getContentLengthLong() > maxBodyBytes) {
                    throw new RequestBodyTooLargeException(maxBodyBytes);
                }
                byte[] raw = RequestBodySupport.readLimited(super.getInputStream(), maxBodyBytes);
                if (raw.length == 0) {
                    cleanedBody = raw;
                    return raw;
                }
                Charset charset = RequestBodySupport.resolveCharset(getCharacterEncoding());
                String json = HtmlUtil.cleanHtmlTag(new String(raw, charset)).trim();
                cleanedBody = json.getBytes(charset);
                return cleanedBody;
            } catch (IOException e) {
                // 原流可能已被部分消费，缓存失败避免重试时静默读到空体/残体。
                bodyReadFailure = e;
                throw e;
            }
        }
    }

    /** 是否是Json请求 */
    public boolean isJsonRequest() {
        String header = super.getHeader(HttpHeaders.CONTENT_TYPE);
        return Strings.CI.startsWith(header, MediaType.APPLICATION_JSON_VALUE);
    }
}
