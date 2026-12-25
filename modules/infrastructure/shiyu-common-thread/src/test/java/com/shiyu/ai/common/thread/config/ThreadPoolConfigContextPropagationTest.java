package com.shiyu.ai.common.thread.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.thread.context.TaskContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证 ThreadPoolConfig 的调度池与任务执行器都传播提交者身份并在任务后
 * 还原/清除：调度任务能看到调度者的用户/租户，无身份提交的任务看不到
 * 上一个任务残留的用户；调度池拒绝时抛异常（Abort）而非 CallerRuns，
 * 且 Bean 显式声明了销毁方法。
 */
class ThreadPoolConfigContextPropagationTest {

    @AfterEach
    void clear() {
        TaskContext.clear();
    }

    private static UserContext user(long userId, long tenantId) {
        UserContext user = new UserContext();
        user.setUserId(userId);
        user.setCurrentTenantId(tenantId);
        return user;
    }

    @Test
    void scheduledTasksSeeSubmitterIdentityAndDoNotLeakToNextTask() throws Exception {
        ThreadPoolProperties properties = new ThreadPoolProperties();
        properties.setScheduledCorePoolSize(1);
        ScheduledExecutorService scheduler =
                new ThreadPoolConfig().scheduledExecutorService(properties);
        try {
            TenantScope.set(new TenantId(7L));
            UserContextHolder.setContext(user(1L, 7L));
            AtomicReference<Long> seenUser = new AtomicReference<>();
            AtomicReference<Long> seenTenant = new AtomicReference<>();
            scheduler
                    .schedule(
                            () -> {
                                seenUser.set(UserContextHolder.getUserId());
                                seenTenant.set(TenantScope.current().orElseThrow().value());
                            },
                            0,
                            TimeUnit.MILLISECONDS)
                    .get(5, TimeUnit.SECONDS);
            assertEquals(1L, seenUser.get());
            assertEquals(7L, seenTenant.get());

            // 无身份提交：单线程调度池复用同一线程，也不能看到上个任务的用户。
            TaskContext.clear();
            AtomicReference<Long> anonymousUser = new AtomicReference<>(-1L);
            scheduler
                    .schedule(
                            () -> anonymousUser.set(UserContextHolder.getUserId()),
                            0,
                            TimeUnit.MILLISECONDS)
                    .get(5, TimeUnit.SECONDS);
            assertNull(anonymousUser.get());
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    void periodicScheduledTaskInstallsCapturedIdentityEachRun() throws Exception {
        ThreadPoolProperties properties = new ThreadPoolProperties();
        properties.setScheduledCorePoolSize(1);
        ScheduledExecutorService scheduler =
                new ThreadPoolConfig().scheduledExecutorService(properties);
        try {
            UserContextHolder.setContext(user(9L, 3L));
            CountDownLatch twoRuns = new CountDownLatch(2);
            AtomicReference<Long> seenUser = new AtomicReference<>();
            var future =
                    scheduler.scheduleWithFixedDelay(
                            () -> {
                                seenUser.set(UserContextHolder.getUserId());
                                twoRuns.countDown();
                            },
                            0,
                            10,
                            TimeUnit.MILLISECONDS);
            assertTrue(twoRuns.await(5, TimeUnit.SECONDS));
            future.cancel(false);
            assertEquals(9L, seenUser.get());
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    void scheduledExecutorRejectsWithAbortAfterShutdown() {
        ThreadPoolProperties properties = new ThreadPoolProperties();
        properties.setScheduledCorePoolSize(1);
        ScheduledExecutorService scheduler =
                new ThreadPoolConfig().scheduledExecutorService(properties);
        scheduler.shutdown();
        // Abort：拒绝显式抛给提交者；CallerRuns 在已关闭时只会静默丢弃。
        assertThrows(
                RejectedExecutionException.class,
                () -> scheduler.schedule(() -> {}, 0, TimeUnit.MILLISECONDS));
    }

    @Test
    void scheduledExecutorBeanDeclaresDestroyMethod() throws Exception {
        Bean bean =
                ThreadPoolConfig.class
                        .getDeclaredMethod("scheduledExecutorService", ThreadPoolProperties.class)
                        .getAnnotation(Bean.class);
        assertEquals("shutdown", bean.destroyMethod());
    }

    @Test
    void threadPoolTaskExecutorPropagatesSubmitterIdentity() throws Exception {
        ThreadPoolProperties properties = new ThreadPoolProperties();
        properties.setCorePoolSize(1);
        properties.setMaxPoolSize(1);
        ThreadPoolTaskExecutor executor = new ThreadPoolConfig().threadPoolTaskExecutor(properties);
        executor.initialize();
        try {
            UserContextHolder.setContext(user(5L, 2L));
            AtomicReference<Long> seenUser = new AtomicReference<>();
            CountDownLatch done = new CountDownLatch(1);
            executor.execute(
                    () -> {
                        seenUser.set(UserContextHolder.getUserId());
                        done.countDown();
                    });
            assertTrue(done.await(5, TimeUnit.SECONDS));
            assertEquals(5L, seenUser.get());
        } finally {
            executor.shutdown();
        }
    }
}
