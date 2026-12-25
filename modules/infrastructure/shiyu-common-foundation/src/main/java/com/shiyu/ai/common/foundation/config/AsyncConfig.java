package com.shiyu.ai.common.foundation.config;

import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import lombok.extern.slf4j.Slf4j;

import org.slf4j.MDC;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.HashMap;
import java.util.Map;

/**
 * 启用 {@code @Async}（类代理）与 {@code @Scheduled}，显式装配异步线程池与未捕获异常处理器：执行器带上下文装饰器，提交时捕获
 * MDC（含 traceId）、租户与用户上下文，工作线程执行时安装、结束后还原，
 * 异步日志可与触发请求串联；void {@code @Async} 方法失败由处理器记 error
 * 全堆栈（类名+方法名），不吞异常。
 *
 * <p>本类是自动配置（登记于 {@code AutoConfiguration.imports}）：应用已自备
 * {@link AsyncTaskExecutor} 时本执行器退让，不顶掉应用/Boot 的执行器；
 * 上下文装饰器另以 Bean 形式暴露，Boot 的执行器构建器会把它组合进其执行器，
 * 退让时 MDC/租户/用户透传语义不丢。
 */
@Slf4j
@EnableAsync(proxyTargetClass = true)
@EnableScheduling
@AutoConfiguration
public class AsyncConfig {

    /**
     * 自定义 @Async 注解使用的线程池，带上下文透传装饰器；容器中已有
     * {@link AsyncTaskExecutor}（应用自备或其它自动配置先行注册）时不装配。
     */
    @Bean(name = {"taskExecutor", "shiyuAsyncExecutor"})
    @ConditionalOnMissingBean(AsyncTaskExecutor.class)
    public AsyncTaskExecutor shiyuAsyncExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("async-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.setTaskDecorator(contextTaskDecorator());
        executor.initialize();
        return executor;
    }

    /**
     * 上下文装饰器 Bean：本类执行器直接内嵌同一装饰逻辑，此 Bean 供 Boot
     * 执行器构建器（组合全部 {@link TaskDecorator} Bean）等外部执行器复用，
     * 使本执行器退让时透传语义仍在。按名退让：应用同名 Bean 可整体替换，
     * 其它装饰器则与之组合而非互相顶掉。
     *
     * @return Spring 任务装饰器
     */
    @Bean(name = "shiyuContextTaskDecorator")
    @ConditionalOnMissingBean(name = "shiyuContextTaskDecorator")
    public TaskDecorator shiyuContextTaskDecorator() {
        return contextTaskDecorator();
    }

    /** 异步执行异常处理：void 方法失败记类名、方法名与全堆栈；已有处理器时退让。 */
    @Bean
    @ConditionalOnMissingBean(AsyncUncaughtExceptionHandler.class)
    public AsyncUncaughtExceptionHandler asyncUncaughtExceptionHandler() {
        return (throwable, method, objects) ->
                log.error(
                        "Async method [{}.{}] failed (paramCount={})",
                        method.getDeclaringClass().getName(),
                        method.getName(),
                        objects == null ? 0 : objects.length,
                        throwable);
    }

    /**
     * 上下文装饰器：装饰时在提交线程捕获 MDC、租户与用户快照，任务在工作线程
     * 安装快照执行、结束后还原工作线程原有上下文；快照为空的部分清空对应
     * 上下文，防止池化线程串话。异常原样抛出，不吞。
     *
     * @return Spring 任务装饰器
     */
    static TaskDecorator contextTaskDecorator() {
        return runnable -> {
            Map<String, String> mdc = MDC.getCopyOfContextMap();
            TenantId tenantId = TenantScope.current().orElse(null);
            UserContext userContext = copy(UserContextHolder.getContext());
            return () -> {
                Map<String, String> previousMdc = MDC.getCopyOfContextMap();
                TenantId previousTenant = TenantScope.current().orElse(null);
                UserContext previousUser = UserContextHolder.getContext();
                try {
                    install(mdc, tenantId, userContext);
                    runnable.run();
                } finally {
                    install(previousMdc, previousTenant, previousUser);
                }
            };
        };
    }

    /** 安装一份上下文快照，空的部分清空。 */
    private static void install(
            Map<String, String> mdc, TenantId tenantId, UserContext userContext) {
        if (mdc == null || mdc.isEmpty()) {
            MDC.clear();
        } else {
            MDC.setContextMap(new HashMap<>(mdc));
        }
        if (tenantId == null) {
            TenantScope.clear();
        } else {
            TenantScope.set(tenantId);
        }
        if (userContext == null) {
            UserContextHolder.clearContext();
        } else {
            UserContextHolder.setContext(copy(userContext));
        }
    }

    /** 用户上下文浅拷贝（extInfo 独立拷贝），防提交线程事后修改串扰。 */
    private static UserContext copy(UserContext source) {
        return source == null ? null : source.copy();
    }
}
