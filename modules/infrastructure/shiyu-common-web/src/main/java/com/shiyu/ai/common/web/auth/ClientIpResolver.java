package com.shiyu.ai.common.web.auth;

/**
 * 当前请求客户端 IP 的来源抽象：调用方（登录限流、审计日志等）只依赖本接口，
 * 代理头是否可信、如何取址由实现决定。
 */
@FunctionalInterface
public interface ClientIpResolver {

    /**
     * 解析当前请求的客户端 IP。
     *
     * @return 客户端 IP 文本；无法确定时返回 {@code "unknown"}
     */
    String currentClientIp();
}
