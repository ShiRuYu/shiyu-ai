package com.shiyu.ai.common.thread.executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.thread.api.PoolType;
import com.shiyu.ai.common.thread.config.ThreadingProperties;
import com.shiyu.ai.common.thread.context.ContextAwareRunnable;
import com.shiyu.ai.common.thread.context.ContextTaskDecorator;
import com.shiyu.ai.common.thread.context.TaskContext;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 验证 Default Thread Pool Manager 相关功能、边界条件、异常路径和协作行为。
 */
class DefaultThreadPoolManagerTest {

    private DefaultThreadPoolManager manager;

    @AfterEach
    void tearDown() {
        TaskContext.clear();
        if (manager != null) manager.shutdownAll();
    }

    @Test
    void createsConfiguredNamedPoolAndPropagatesTaskContext() throws Exception {
        ThreadingProperties properties = new ThreadingProperties();
        ThreadingProperties.PoolProperties worker = new ThreadingProperties.PoolProperties();
        worker.setType(PoolType.IO_INTENSIVE);
        worker.setCoreSize(1);
        worker.setMaxSize(1);
        worker.setQueueCapacity(4);
        worker.setThreadNamePrefix("test-worker");
        properties.getPools().put("knowledge-ingestion", worker);

        manager = new DefaultThreadPoolManager(properties, new ContextTaskDecorator());
        ExecutorService executor = manager.getExecutor("knowledge-ingestion");

        assertSame(executor, manager.getExecutor("knowledge-ingestion"));
        SafeExecutorService safeExecutor = (SafeExecutorService) executor;
        ThreadPoolExecutor delegate = (ThreadPoolExecutor) safeExecutor.getDelegate();
        assertEquals(1, delegate.getCorePoolSize());
        assertEquals(1, delegate.getMaximumPoolSize());
        assertEquals(4, delegate.getQueue().remainingCapacity());

        // 提交线程绑定租户 7、用户 42：工作线程上应看到同一身份
        TenantScope.set(new TenantId(7L));
        UserContext user = new UserContext();
        user.setUserId(42L);
        user.setCurrentTenantId(7L);
        UserContextHolder.setContext(user);
        Callable<Long> readTenant = () -> TenantScope.require().value();
        Callable<Long> readUser = () -> UserContextHolder.getUserId();
        assertEquals(7L, executor.submit(readTenant).get(5, TimeUnit.SECONDS));
        assertEquals(42L, executor.submit(readUser).get(5, TimeUnit.SECONDS));

        // 换一个没有身份的提交线程提交任务：工作线程上不应残留上一个任务的身份
        TaskContext.clear();
        Callable<Boolean> tenantEmpty = () -> TenantScope.current().isEmpty();
        Callable<Long> readUserAgain = () -> UserContextHolder.getUserId();
        assertTrue(executor.submit(tenantEmpty).get(5, TimeUnit.SECONDS));
        assertNull(executor.submit(readUserAgain).get(5, TimeUnit.SECONDS));

        assertTrue(
                delegate.getThreadFactory()
                        .newThread(() -> {})
                        .getName()
                        .startsWith("shiyu-test-worker-io-thread-"));
    }

    @Test
    void restoresOriginalContextAfterDecoratedTaskFinishes() {
        // 当前线程身份 A：租户 7、用户 1
        TenantScope.set(new TenantId(7L));
        UserContext userA = new UserContext();
        userA.setUserId(1L);
        UserContextHolder.setContext(userA);

        // 在身份 B（租户 8、用户 2）的线程状态下构造任务，构造时捕获 B
        TenantScope.set(new TenantId(8L));
        UserContext userB = new UserContext();
        userB.setUserId(2L);
        UserContextHolder.setContext(userB);
        AtomicLong seenTenant = new AtomicLong();
        ContextAwareRunnable task =
                new ContextAwareRunnable(
                        () -> {
                            seenTenant.set(TenantScope.require().value());
                            TenantScope.set(new TenantId(9L));
                        });

        // 恢复当前线程为 A，再执行任务
        TenantScope.set(new TenantId(7L));
        UserContextHolder.setContext(userA);
        task.run();

        // 任务体内看到的是 B，执行完后当前线程恢复为 A（任务内对租户的改写不泄漏）
        assertEquals(8L, seenTenant.get());
        assertEquals(7L, TenantScope.require().value());
        assertEquals(1L, UserContextHolder.getUserId());
    }
}
