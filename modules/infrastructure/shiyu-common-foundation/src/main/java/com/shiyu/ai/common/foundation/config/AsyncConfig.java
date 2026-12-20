package com.shiyu.ai.common.foundation.config;

import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import lombok.extern.slf4j.Slf4j;

import org.slf4j.MDC;
import org.springframework.aop.interceptor.AsyncUncaughtExceptionHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.annotation.AsyncConfigurer;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * 启用 {@code @Async}（类代理）与 {@code @Scheduled}，并通过 {@link AsyncConfigurer}
 * 显式装配异步线程池与未捕获异常处理器：执行器带上下文装饰器，提交时捕获
 * MDC（含 traceId）、租户与用户上下文，工作线程执行时安装、结束后还原，
 * 异步日志可与触发请求串联；void {@code @Async} 方法失败由处理器记 error
 * 全堆栈（类名+方法名），不吞异常。
 */
@Slf4j
@EnableAsync(proxyTargetClass = true)
@EnableScheduling
@Configuration
public class AsyncConfig implements AsyncConfigurer {

    /** 自定义 @Async 注解使用的线程池，带上下文透传装饰器。 */
    @Bean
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

    /** 异步执行异常处理：void 方法失败记类名、方法名与全堆栈。 */
    @Bean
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
     * {@code @Async} 默认执行器：显式返回 {@link #shiyuAsyncExecutor()}，
     * 不依赖框架按 Bean 名猜测。
     *
     * @return 带上下文装饰器的异步线程池
     */
    @Override
    public Executor getAsyncExecutor() {
        return shiyuAsyncExecutor();
    }

    /**
     * {@code @Async} void 方法未捕获异常处理器：显式返回
     * {@link #asyncUncaughtExceptionHandler()}，确保失败有堆栈日志。
     *
     * @return 异步未捕获异常处理器
     */
    @Override
    public AsyncUncaughtExceptionHandler getAsyncUncaughtExceptionHandler() {
        return asyncUncaughtExceptionHandler();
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
        if (source == null) {
            return null;
        }
        UserContext copy = new UserContext();
        copy.setUserId(source.getUserId());
        copy.setToken(source.getToken());
        copy.setUserType(source.getUserType());
        copy.setLoginTime(source.getLoginTime());
        copy.setExpireTime(source.getExpireTime());
        copy.setIpaddr(source.getIpaddr());
        copy.setLoginLocation(source.getLoginLocation());
        copy.setBrowser(source.getBrowser());
        copy.setOs(source.getOs());
        copy.setUsername(source.getUsername());
        copy.setNickName(source.getNickName());
        copy.setAvatar(source.getAvatar());
        copy.setExtInfo(source.getExtInfo() == null ? null : new HashMap<>(source.getExtInfo()));
        copy.setHomeTenantId(source.getHomeTenantId());
        copy.setCurrentTenantId(source.getCurrentTenantId());
        copy.setCurrentRoleId(source.getCurrentRoleId());
        copy.setCurrentRoleCode(source.getCurrentRoleCode());
        copy.setSwitchMode(source.getSwitchMode());
        copy.setSwitchFromTenantId(source.getSwitchFromTenantId());
        return copy;
    }
}
