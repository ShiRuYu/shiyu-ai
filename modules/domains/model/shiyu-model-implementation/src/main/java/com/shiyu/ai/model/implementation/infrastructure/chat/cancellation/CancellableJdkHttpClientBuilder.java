package com.shiyu.ai.model.implementation.infrastructure.chat.cancellation;

import com.shiyu.ai.common.foundation.http.HttpClientFactory;

import dev.langchain4j.http.client.HttpClient;
import dev.langchain4j.http.client.HttpClientBuilder;
import dev.langchain4j.http.client.jdk.JdkHttpClient;
import dev.langchain4j.http.client.jdk.JdkHttpClientBuilder;

import java.time.Duration;

/** 创建使用可取消服务端事件流传输的 JDK HTTP 客户端。 */
public final class CancellableJdkHttpClientBuilder implements HttpClientBuilder {
    // 连接超时走统一工厂默认值（此前未设、连接可无限挂起）；同步设到 delegate
    // 字段使 connectTimeout() 读数与实际 builder 一致，调用方再设则覆盖。
    private final JdkHttpClientBuilder delegate =
            new JdkHttpClientBuilder()
                    .httpClientBuilder(HttpClientFactory.builder())
                    .connectTimeout(HttpClientFactory.DEFAULT_CONNECT_TIMEOUT);

    @Override
    public Duration connectTimeout() {
        return delegate.connectTimeout();
    }

    @Override
    public HttpClientBuilder connectTimeout(Duration timeout) {
        delegate.connectTimeout(timeout);
        return this;
    }

    @Override
    public Duration readTimeout() {
        return delegate.readTimeout();
    }

    @Override
    public HttpClientBuilder readTimeout(Duration timeout) {
        delegate.readTimeout(timeout);
        return this;
    }

    @Override
    public HttpClient build() {
        return new CancellableJdkHttpClient(
                new JdkHttpClient(delegate),
                delegate.httpClientBuilder().build(),
                delegate.readTimeout());
    }
}
