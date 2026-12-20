package com.shiyu.ai.common.web.filter;

import cn.hutool.core.io.IoUtil;

import com.shiyu.ai.common.foundation.CharConstants;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;

/**
 * 可重复读取请求体的请求包装：构造时把整个请求体读入内存，
 * 之后每次 {@link #getInputStream()}/{@link #getReader()} 都从头返回一份新流，
 * 解决 Servlet 请求体只能消费一次的问题；请求体大小不受限，大文件上传不要套本包装。
 */
public class RepeatedlyRequestWrapper extends HttpServletRequestWrapper {
    /** 构造时预读的完整请求体字节，后续每次取流都基于它新建。 */
    private final byte[] body;

    /**
     * 把请求与响应编码设为 UTF-8，并立即读完请求体存入内存（原流随即被消费）。
     *
     * @param request 被包装的原始请求
     * @param response 当前响应，仅用于设置 UTF-8 编码
     * @throws IOException 读取请求体失败时抛出
     */
    public RepeatedlyRequestWrapper(HttpServletRequest request, ServletResponse response)
            throws IOException {
        super(request);
        request.setCharacterEncoding(CharConstants.UTF8);
        response.setCharacterEncoding(CharConstants.UTF8);

        body = IoUtil.readBytes(request.getInputStream(), false);
    }

    /**
     * 基于内存中的请求体新建字符流，每次调用都从头读起，可重复调用。
     *
     * @return 读取完整请求体的新 {@link BufferedReader}
     */
    @Override
    public BufferedReader getReader() throws IOException {
        return new BufferedReader(new InputStreamReader(getInputStream()));
    }

    /**
     * 基于内存中的请求体新建字节流，每次调用都从头读起，可重复调用；
     * 流为同步阻塞读，不支持异步 {@code ReadListener}。
     *
     * @return 读取完整请求体的新 {@link ServletInputStream}
     */
    @Override
    public ServletInputStream getInputStream() throws IOException {
        final ByteArrayInputStream bais = new ByteArrayInputStream(body);
        return new ServletInputStream() {
            /**
             * 读下一个字节。
             *
             * @return 字节值（0-255）；请求体读完时返回 -1
             */
            @Override
            public int read() throws IOException {
                return bais.read();
            }

            /**
             * 返回剩余未读字节数，随读取进度递减。
             *
             * @return 剩余未读字节数
             */
            @Override
            public int available() throws IOException {
                return bais.available();
            }

            /**
             * 请求体全部读完（无剩余字节）时返回 {@code true}。
             *
             * @return 已读完时为 {@code true}
             */
            @Override
            public boolean isFinished() {
                return bais.available() == 0;
            }

            /**
             * 固定返回 {@code true}：请求体已在内存中，可立即同步读取
             * （异步 {@code ReadListener} 仍不支持）。
             *
             * @return 恒为 {@code true}
             */
            @Override
            public boolean isReady() {
                return true;
            }

            /**
             * 空实现：不支持异步读取，监听器不会被回调。
             *
             * @param readListener 异步读监听器，被忽略
             */
            @Override
            public void setReadListener(ReadListener readListener) {}
        };
    }
}
