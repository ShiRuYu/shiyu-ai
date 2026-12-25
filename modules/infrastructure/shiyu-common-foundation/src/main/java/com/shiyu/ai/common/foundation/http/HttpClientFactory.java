package com.shiyu.ai.common.foundation.http;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Objects;

/**
 * JDK {@link HttpClient} 的统一工厂：连接超时收口到一处，
 * 默认 {@link #DEFAULT_CONNECT_TIMEOUT}（10 秒），不再各调用点
 * 自建 builder、有的不设连接超时（连接可无限挂起）。
 *
 * <p>只统一连接超时；请求级超时仍由调用方在 {@code HttpRequest}
 * 上声明（模型调用、URL 导入的耗时量级不同，不在此一刀切），
 * 重定向策略等差异经 {@link #builder(Duration)} 拿到预置 builder
 * 后自行追加。
 */
public final class HttpClientFactory {

    /** 默认连接超时：与既有模型/导入调用点的 10 秒一致。 */
    public static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);

    private HttpClientFactory() {}

    /**
     * 以默认连接超时创建客户端。
     *
     * @return 连接超时 10 秒的 HttpClient
     */
    public static HttpClient newClient() {
        return builder(DEFAULT_CONNECT_TIMEOUT).build();
    }

    /**
     * 以指定连接超时创建客户端（如回环控制通道用更短的 2 秒）。
     *
     * @param connectTimeout 连接超时，必须为正
     * @return 指定连接超时的 HttpClient
     */
    public static HttpClient newClient(Duration connectTimeout) {
        return builder(connectTimeout).build();
    }

    /**
     * 预置连接超时的 builder，供还需追加重定向策略、执行器等
     * 定制的调用点（以及需要把 builder 交给第三方库的场景）使用。
     *
     * @param connectTimeout 连接超时，必须为正
     * @return 已设连接超时的 builder
     */
    public static HttpClient.Builder builder(Duration connectTimeout) {
        Objects.requireNonNull(connectTimeout, "connectTimeout");
        if (connectTimeout.isZero() || connectTimeout.isNegative()) {
            throw new IllegalArgumentException("connectTimeout must be positive: " + connectTimeout);
        }
        return HttpClient.newBuilder().connectTimeout(connectTimeout);
    }

    /**
     * 预置默认连接超时的 builder。
     *
     * @return 连接超时 10 秒的 builder
     */
    public static HttpClient.Builder builder() {
        return builder(DEFAULT_CONNECT_TIMEOUT);
    }
}
