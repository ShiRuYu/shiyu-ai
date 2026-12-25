package com.shiyu.ai.common.web.filter;

import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

/**
 * 请求体内存缓冲的共享支撑：大小上限、限额读取、字符集解析与内存字节流，
 * 供 {@link RepeatedlyRequestWrapper} 与 {@link XssHttpServletRequestWrapper} 共用，
 * 避免两处各写一份上限与字符集口径后漂移。
 */
final class RequestBodySupport {

    /**
     * 默认请求体上限 10 MiB：JSON 请求（对话、配置、文档正文等）远小于此值，
     * 大文件走 multipart 上传（不受本上限约束，因两个包装都只缓冲 JSON 体）；
     * 超限即拒绝，避免无界读入内存被大请求打爆堆。
     */
    static final long DEFAULT_MAX_BODY_BYTES = 10L * 1024 * 1024;

    private RequestBodySupport() {}

    /**
     * 校验上限配置合法：必须为正且不超过 {@code byte[]} 可承载范围（请求体整体进内存）。
     *
     * @param maxBodyBytes 配置的上限字节数
     * @return 原值，合法时返回
     * @throws IllegalArgumentException 上限非正或过大时抛出，启动/构造期 fail-fast
     */
    static long validateMaxBodyBytes(long maxBodyBytes) {
        if (maxBodyBytes <= 0 || maxBodyBytes > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "maxBodyBytes 必须为正且不超过 " + Integer.MAX_VALUE + ": " + maxBodyBytes);
        }
        return maxBodyBytes;
    }

    /**
     * 限额读完输入流：边读边累计，累计超过上限立即抛 {@link RequestBodyTooLargeException}，
     * 不再继续读入（内存占用至多上限加一个读缓冲），也不返回截断的部分请求体。
     *
     * @param input 原始请求体流
     * @param maxBodyBytes 上限字节数（调用方已校验合法）
     * @return 完整请求体字节
     * @throws RequestBodyTooLargeException 请求体超过上限时抛出
     * @throws IOException 读取失败时抛出
     */
    static byte[] readLimited(InputStream input, long maxBodyBytes) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > maxBodyBytes) {
                throw new RequestBodyTooLargeException(maxBodyBytes);
            }
            output.write(buffer, 0, read);
        }
        return output.toByteArray();
    }

    /**
     * 解析请求字符集：优先请求声明的 encoding，为空或 JVM 不支持该编码名时回退 UTF-8
     * （JSON 默认编码），不依赖平台默认字符集。
     *
     * @param encoding {@code HttpServletRequest.getCharacterEncoding()} 的返回值，可为 null
     * @return 可用字符集，恒非 null
     */
    static Charset resolveCharset(String encoding) {
        if (encoding == null || encoding.isBlank()) {
            return StandardCharsets.UTF_8;
        }
        try {
            return Charset.forName(encoding.trim());
        } catch (IllegalArgumentException e) {
            // UnsupportedCharsetException / IllegalCharsetNameException 均为其子类。
            return StandardCharsets.UTF_8;
        }
    }

    /**
     * 基于内存字节新建同步阻塞的 {@link ServletInputStream}，每次调用从头读起；
     * 不支持异步 {@code ReadListener}（请求体已在内存中，{@code isReady} 恒为 true）。
     *
     * @param body 完整请求体字节
     * @return 读取该字节数组的新流
     */
    static ServletInputStream byteArrayStream(byte[] body) {
        ByteArrayInputStream input = new ByteArrayInputStream(body);
        return new ServletInputStream() {
            @Override
            public int read() {
                return input.read();
            }

            @Override
            public int read(byte[] bytes, int offset, int length) {
                return input.read(bytes, offset, length);
            }

            @Override
            public int available() {
                return input.available();
            }

            @Override
            public boolean isFinished() {
                return input.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener readListener) {}
        };
    }
}
