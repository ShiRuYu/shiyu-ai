package com.shiyu.ai.common.thread.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.common.foundation.context.UserContextHolder;
import com.shiyu.ai.common.foundation.context.model.UserContext;
import com.shiyu.ai.common.thread.api.PoolType;
import com.shiyu.ai.common.thread.config.ThreadingProperties;
import com.shiyu.ai.common.thread.executor.DefaultThreadPoolManager;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 验证上下文在池化线程上的传递与还原：任务能看到提交线程的身份，跑完后工作线程恢复原有身份，
 * 不同租户的任务在同一工作线程上不互相串户。
 */
class ContextPropagationLeakTest {

    private DefaultThreadPoolManager manager;

    @AfterEach
    void tearDown() {
        TaskContext.clear();
        if (manager != null) manager.shutdownAll();
    }

    private static UserContext user(long userId, long tenantId) {
        UserContext user = new UserContext();
        user.setUserId(userId);
        user.setCurrentTenantId(tenantId);
        return user;
    }

    @Test
    void callableDoesNotDestroyWorkerOriginalContext() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            // 先在工作线程上种下原始上下文 A（走原始 executor，不经过装饰）
            CountDownLatch seeded = new CountDownLatch(1);
            worker.execute(
                    () -> {
                        TenantScope.set(new TenantId(7L));
                        UserContextHolder.setContext(user(1L, 7L));
                        seeded.countDown();
                    });
            assertTrue(seeded.await(5, TimeUnit.SECONDS));

            // 提交线程的快照是 B
            TenantScope.set(new TenantId(8L));
            UserContextHolder.setContext(user(2L, 8L));
            Callable<Long> readTenant = () -> TenantScope.require().value();
            ContextAwareCallable<Long> task = new ContextAwareCallable<>(readTenant);
            assertEquals(8L, worker.submit(task).get(5, TimeUnit.SECONDS));

            // 任务跑完后，工作线程应恢复原始上下文 A
            AtomicLong afterTenant = new AtomicLong();
            AtomicReference<Long> afterUser = new AtomicReference<>();
            CountDownLatch read = new CountDownLatch(1);
            worker.execute(
                    () -> {
                        afterTenant.set(TenantScope.require().value());
                        afterUser.set(UserContextHolder.getUserId());
                        read.countDown();
                    });
            assertTrue(read.await(5, TimeUnit.SECONDS));
            assertEquals(7L, afterTenant.get());
            assertEquals(1L, afterUser.get());
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void sequentialTasksOnSameWorkerDoNotLeakAcrossTenants() throws Exception {
        ThreadingProperties properties = new ThreadingProperties();
        ThreadingProperties.PoolProperties pool = new ThreadingProperties.PoolProperties();
        pool.setType(PoolType.IO_INTENSIVE);
        pool.setCoreSize(1);
        pool.setMaxSize(1);
        pool.setQueueCapacity(8);
        properties.getPools().put("single", pool);

        manager = new DefaultThreadPoolManager(properties, new ContextTaskDecorator());
        ExecutorService executor = manager.getExecutor("single");

        // 租户 7 的任务
        TenantScope.set(new TenantId(7L));
        UserContextHolder.setContext(user(1L, 7L));
        Callable<Long> readTenant = () -> TenantScope.require().value();
        assertEquals(7L, executor.submit(readTenant).get(5, TimeUnit.SECONDS));

        // 租户 8 的任务：同一工作线程上不应看到 7 的残留
        TenantScope.set(new TenantId(8L));
        UserContextHolder.setContext(user(2L, 8L));
        assertEquals(8L, executor.submit(readTenant).get(5, TimeUnit.SECONDS));

        // 无身份的任务：工作线程上不应残留任何身份
        TaskContext.clear();
        Callable<Boolean> tenantEmpty = () -> TenantScope.current().isEmpty();
        Callable<Long> readUser = () -> UserContextHolder.getUserId();
        assertTrue(executor.submit(tenantEmpty).get(5, TimeUnit.SECONDS));
        assertNull(executor.submit(readUser).get(5, TimeUnit.SECONDS));
    }

    @Test
    void supplyAsyncPropagatesSubmittingContext() throws Exception {
        TenantScope.set(new TenantId(7L));
        UserContextHolder.setContext(user(42L, 7L));
        assertEquals(
                7L,
                ContextAwareRunnable.supplyAsync(() -> TenantScope.require().value())
                        .get(5, TimeUnit.SECONDS));
        assertEquals(
                42L,
                ContextAwareRunnable.supplyAsync(() -> UserContextHolder.getUserId())
                        .get(5, TimeUnit.SECONDS));
    }

    @Test
    void runnableRunRestoresOuterContextAfterNestedTask() {
        // 外层任务身份 A 内部跑一个快照 B 的任务：内层跑完后外层仍是 A
        TenantScope.set(new TenantId(7L));
        UserContextHolder.setContext(user(1L, 7L));
        AtomicLong innerSeen = new AtomicLong();
        ContextAwareRunnable outer =
                new ContextAwareRunnable(
                        () -> {
                            TenantScope.set(new TenantId(8L));
                            UserContextHolder.setContext(user(2L, 8L));
                            ContextAwareRunnable inner =
                                    new ContextAwareRunnable(
                                            () ->
                                                    innerSeen.set(
                                                            TenantScope.require().value()));
                            // 内层任务构造时捕获的是当前线程的 B 快照
                            inner.run();
                            assertEquals(8L, TenantScope.require().value());
                        });
        // 外层任务构造时捕获 A；run() 在当前线程执行，跑完应恢复 A
        outer.run();
        assertEquals(8L, innerSeen.get());
        assertEquals(7L, TenantScope.require().value());
        assertEquals(1L, UserContextHolder.getUserId());
    }
}
