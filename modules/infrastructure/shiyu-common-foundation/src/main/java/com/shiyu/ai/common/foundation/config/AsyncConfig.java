package com.shiyu.ai.common.foundation.config;

import lombok.extern.slf4j.Slf4j;

import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 启用 {@code @Async}（类代理）与 {@code @Scheduled}，并提供异步线程池与未捕获异常处理器。
 */
@Slf4j
@EnableAsync(proxyTargetClass = true)
@EnableScheduling
@Configuration
public class AsyncConfig {

    /** 自定义 @Async 注解使用的线程池 */
    @Bean
    public AsyncTaskExecutor shiyuAsyncExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("async-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }

    /** 异步执行异常处理 */
    @Bean
    public AsyncUncaughtExceptionHandler asyncUncaughtExceptionHandler() {
        return (throwable, method, objects) ->
                log.error(
                        "Async method [{}] failed (paramCount={})",
                        method.getName(),
                        objects == null ? 0 : objects.length,
                        throwable);
    }
}
