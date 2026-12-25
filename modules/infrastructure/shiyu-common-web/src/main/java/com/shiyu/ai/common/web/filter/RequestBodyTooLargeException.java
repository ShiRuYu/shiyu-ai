package com.shiyu.ai.common.web.filter;

import java.io.IOException;

/**
 * 请求体超过内存缓冲上限时抛出，对应 HTTP 413（Payload Too Large）语义。
 *
 * <p>继承 {@link IOException} 以符合 {@code getInputStream()}/{@code getReader()} 的声明签名；
 * 过滤器层（{@link RepeatableFilter}）捕获后直接 {@code sendError(413)}，MVC 层读取时
 * 则由全局异常处理器解包映射为 413，不与请求体格式错误（400）混淆。
 */
public class RequestBodyTooLargeException extends IOException {

    private static final long serialVersionUID = 1L;

    /** 被突破的请求体字节上限。 */
    private final long maxBodyBytes;

    /**
     * @param maxBodyBytes 请求体字节上限
     */
    public RequestBodyTooLargeException(long maxBodyBytes) {
        super("请求体超过大小上限: maxBodyBytes=" + maxBodyBytes);
        this.maxBodyBytes = maxBodyBytes;
    }

    /**
     * @return 请求体字节上限
     */
    public long getMaxBodyBytes() {
        return maxBodyBytes;
    }
}
