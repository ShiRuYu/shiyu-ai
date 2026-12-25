package com.shiyu.ai.common.web.filter;

import com.shiyu.ai.common.foundation.CharConstants;

import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;

/**
 * 可重复读取请求体的请求包装：构造时把整个请求体限额读入内存，
 * 之后每次 {@link #getInputStream()}/{@link #getReader()} 都从头返回一份新流，
 * 解决 Servlet 请求体只能消费一次的问题。
 *
 * <p>请求体超过上限（默认 10 MiB，可经构造参数调整）时抛
 * {@link RequestBodyTooLargeException}（413 语义），
 * 不无界缓冲；大文件上传走 multipart，不要套本包装。
 */
public class RepeatedlyRequestWrapper extends HttpServletRequestWrapper {
    /** 构造时预读的完整请求体字节，后续每次取流都基于它新建。 */
    private final byte[] body;

    /**
     * 以默认上限构造，见 {@link #RepeatedlyRequestWrapper(HttpServletRequest, ServletResponse, long)}。
     *
     * @param request 被包装的原始请求
     * @param response 当前响应，仅用于设置 UTF-8 编码
     * @throws RequestBodyTooLargeException 请求体超过默认上限时抛出
     * @throws IOException 读取请求体失败时抛出
     */
    public RepeatedlyRequestWrapper(HttpServletRequest request, ServletResponse response)
            throws IOException {
        this(request, response, RequestBodySupport.DEFAULT_MAX_BODY_BYTES);
    }

    /**
     * 把请求与响应编码设为 UTF-8，并立即限额读完请求体存入内存（原流随即被消费）。
     * 仅做流式累计限额、不按 {@code Content-Length} 预检：被包装的可能是
     * {@link XssHttpServletRequestWrapper}，其声明长度是净化前长度，与实际读到的
     * 净化后字节数不一致，按声明长度预检会误拒。
     *
     * @param request 被包装的原始请求
     * @param response 当前响应，仅用于设置 UTF-8 编码
     * @param maxBodyBytes 请求体字节上限，必须为正
     * @throws RequestBodyTooLargeException 请求体超过上限时抛出
     * @throws IOException 读取请求体失败时抛出
     * @throws IllegalArgumentException 上限非正或过大时抛出
     */
    public RepeatedlyRequestWrapper(
            HttpServletRequest request, ServletResponse response, long maxBodyBytes)
            throws IOException {
        super(request);
        long limit = RequestBodySupport.validateMaxBodyBytes(maxBodyBytes);
        request.setCharacterEncoding(CharConstants.UTF8);
        response.setCharacterEncoding(CharConstants.UTF8);

        body = RequestBodySupport.readLimited(request.getInputStream(), limit);
    }

    /**
     * 基于内存中的请求体新建字符流，每次调用都从头读起，可重复调用。
     * 字符集取调用时请求的 encoding（构造时已设为 UTF-8，下游改设后以改设为准），
     * encoding 为空或不支持时回退 UTF-8，不用平台默认字符集。
     *
     * @return 读取完整请求体的新 {@link BufferedReader}
     */
    @Override
    public BufferedReader getReader() throws IOException {
        return new BufferedReader(
                new InputStreamReader(
                        getInputStream(),
                        RequestBodySupport.resolveCharset(getCharacterEncoding())));
    }

    /**
     * 基于内存中的请求体新建字节流，每次调用都从头读起，可重复调用；
     * 流为同步阻塞读，不支持异步 {@code ReadListener}。
     *
     * @return 读取完整请求体的新 {@link ServletInputStream}
     */
    @Override
    public ServletInputStream getInputStream() throws IOException {
        return RequestBodySupport.byteArrayStream(body);
    }
}
