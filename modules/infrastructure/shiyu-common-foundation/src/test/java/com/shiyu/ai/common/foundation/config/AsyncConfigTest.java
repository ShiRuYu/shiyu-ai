package com.shiyu.ai.common.foundation.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证 AsyncConfig 显式装配：AsyncConfigurer 返回执行器与异常处理器，
 * 上下文装饰器透传 MDC/租户/用户并在结束后还原，异常不吞。
 */
class AsyncConfigTest {

    @AfterEach
    void clearContext() {
        MDC.clear();
        TenantScope.clear();
        UserContextHolder.clearContext();
    }

    @Test
    void asyncConfigurerExposesExecutorAndHandler() {
        AsyncConfig config = new AsyncConfig();

        assertNotNull(config.getAsyncExecutor());
        assertNotNull(config.getAsyncUncaughtExceptionHandler());
    }

    @Test
    void decoratorPropagatesAndRestoresContext() {
        MDC.put("traceId", "trace-async");
        TenantScope.set(new TenantId(7L));
        UserContext user = new UserContext();
        user.setUserId(42L);
        UserContextHolder.setContext(user);

        TaskDecorator decorator = AsyncConfig.contextTaskDecorator();
        AtomicReference<String> seenTrace = new AtomicReference<>();
        AtomicReference<Long> seenTenant = new AtomicReference<>();
        AtomicReference<Long> seenUser = new AtomicReference<>();
        Runnable task =
                decorator.decorate(
                        () -> {
                            seenTrace.set(MDC.get("traceId"));
                            seenTenant.set(TenantScope.require().value());
                            seenUser.set(UserContextHolder.getUserId());
                        });

        // 模拟工作线程残留上下文：执行时应被快照覆盖，结束后还原残留值。
        MDC.put("traceId", "stale");
        TenantScope.set(new TenantId(99L));
        UserContextHolder.clearContext();
        task.run();

        assertEquals("trace-async", seenTrace.get());
        assertEquals(7L, seenTenant.get());
        assertEquals(42L, seenUser.get());
        assertEquals("stale", MDC.get("traceId"));
        assertEquals(99L, TenantScope.require().value());
        assertNull(UserContextHolder.getUserId());
    }

    @Test
    void decoratorDoesNotSwallowExceptions() {
        TaskDecorator decorator = AsyncConfig.contextTaskDecorator();
        Runnable task =
                decorator.decorate(
                        () -> {
                            throw new IllegalStateException("async boom");
                        });

        assertThrows(IllegalStateException.class, task::run);
    }
}
