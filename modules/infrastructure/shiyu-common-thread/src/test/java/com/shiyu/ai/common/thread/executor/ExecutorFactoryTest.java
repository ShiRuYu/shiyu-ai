package com.shiyu.ai.common.thread.executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.common.thread.api.PoolType;
import com.shiyu.ai.common.thread.config.ThreadingProperties;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 验证执行器工厂：虚拟线程是真虚拟线程且带信号量并发上限，平台线程工厂不再对
 * VIRTUAL 静默回落，池配置生效。
 */
class ExecutorFactoryTest {

    @Test
    void platformFactoryRejectsVirtualPoolExplicitly() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> new PlatformExecutorFactory().createExecutor(PoolType.VIRTUAL, "x"));
    }

    @Test
    void virtualFactoryCreatesRealVirtualThreads() throws Exception {
        ExecutorService executor =
                new VirtualExecutorFactory().createExecutor(PoolType.VIRTUAL, "vt");
        try {
            Callable<Boolean> isVirtual = () -> Thread.currentThread().isVirtual();
            Callable<String> threadName = () -> Thread.currentThread().getName();
            assertTrue(executor.submit(isVirtual).get(5, TimeUnit.SECONDS));
            assertTrue(
                    executor.submit(threadName).get(5, TimeUnit.SECONDS).startsWith("shiyu-vt-virtual-"));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void defaultFactoryRoutesVirtualToVirtualThreads() throws Exception {
        ExecutorService executor =
                new DefaultExecutorFactory(new ThreadingProperties())
                        .createExecutor(PoolType.VIRTUAL, "vt");
        try {
            Callable<Boolean> isVirtual = () -> Thread.currentThread().isVirtual();
            assertTrue(executor.submit(isVirtual).get(5, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void defaultFactoryUsesPlatformThreadsForDefaultPool() throws Exception {
        ExecutorService executor =
                new DefaultExecutorFactory(new ThreadingProperties())
                        .createExecutor(PoolType.DEFAULT, "worker");
        try {
            Callable<Boolean> isVirtual = () -> Thread.currentThread().isVirtual();
            Callable<String> threadName = () -> Thread.currentThread().getName();
            assertFalse(executor.submit(isVirtual).get(5, TimeUnit.SECONDS));
            assertTrue(
                    executor.submit(threadName).get(5, TimeUnit.SECONDS).startsWith("shiyu-worker-thread-"));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void platformFactoryHonorsPoolConfiguration() {
        ThreadingProperties properties = new ThreadingProperties();
        ThreadingProperties.PoolProperties pool = new ThreadingProperties.PoolProperties();
        pool.setCoreSize(2);
        pool.setMaxSize(2);
        pool.setQueueCapacity(10);
        pool.setThreadNamePrefix("cfg");
        properties.getPools().put("cfg", pool);

        ExecutorService executor =
                new PlatformExecutorFactory(properties).createExecutor(PoolType.DEFAULT, "cfg");
        try {
            ThreadPoolExecutor threadPool = (ThreadPoolExecutor) executor;
            assertEquals(2, threadPool.getCorePoolSize());
            assertEquals(2, threadPool.getMaximumPoolSize());
            assertEquals(10, threadPool.getQueue().remainingCapacity());
            assertTrue(
                    threadPool.getThreadFactory().newThread(() -> {}).getName().startsWith("shiyu-cfg-thread-"));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void virtualExecutorLimitsConcurrencyToConfiguredBound() throws Exception {
        ExecutorService executor =
                new VirtualExecutorFactory(2).createExecutor(PoolType.VIRTUAL, "vt-limit");
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maxActive = new AtomicInteger();
        AtomicInteger started = new AtomicInteger();
        CountDownLatch firstTwoStarted = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        Callable<Void> blockingTask =
                () -> {
                    started.incrementAndGet();
                    int current = active.incrementAndGet();
                    maxActive.accumulateAndGet(current, Math::max);
                    firstTwoStarted.countDown();
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } finally {
                        active.decrementAndGet();
                    }
                    return null;
                };
        try {
            List<Future<Void>> futures = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                futures.add(executor.submit(blockingTask));
            }
            assertTrue(firstTwoStarted.await(5, TimeUnit.SECONDS));
            // 给超限任务留出误启动的时间窗：上限 2 时只能有 2 个任务体在跑。
            Thread.sleep(200);
            assertEquals(2, started.get());
            release.countDown();
            for (Future<Void> future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
            assertEquals(4, started.get());
            assertEquals(2, maxActive.get());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void virtualConcurrencyLimitFromPoolConfiguration() throws Exception {
        ThreadingProperties properties = new ThreadingProperties();
        ThreadingProperties.PoolProperties pool = new ThreadingProperties.PoolProperties();
        pool.setVirtualConcurrencyLimit(1);
        properties.getPools().put("vt-cfg", pool);

        ExecutorService executor =
                new DefaultExecutorFactory(properties).createExecutor(PoolType.VIRTUAL, "vt-cfg");
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        try {
            Future<?> first =
                    executor.submit(
                            () -> {
                                firstStarted.countDown();
                                release.await(5, TimeUnit.SECONDS);
                                return null;
                            });
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS));
            Future<?> second =
                    executor.submit(
                            () -> {
                                secondStarted.countDown();
                                return null;
                            });
            assertFalse(secondStarted.await(200, TimeUnit.MILLISECONDS));
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
            assertTrue(secondStarted.await(5, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void virtualExecutorWaitingTaskInterruptedByShutdownNowCompletesFuture() throws Exception {
        ExecutorService executor =
                new VirtualExecutorFactory(1).createExecutor(PoolType.VIRTUAL, "vt-wait");
        CountDownLatch firstStarted = new CountDownLatch(1);
        try {
            Future<?> first =
                    executor.submit(
                            () -> {
                                firstStarted.countDown();
                                new CountDownLatch(1).await(5, TimeUnit.SECONDS);
                                return null;
                            });
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS));
            Future<?> waiting = executor.submit(() -> null);
            // 等第二个任务的虚拟线程停在等许可处，再强制关闭中断它。
            Thread.sleep(200);
            executor.shutdownNow();
            // 等许可被中断的任务 Future 必须完成（取消），不能永久挂起。
            assertThrows(CancellationException.class, () -> waiting.get(5, TimeUnit.SECONDS));
            assertThrows(ExecutionException.class, () -> first.get(5, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void virtualExecutorFactoryRejectsNonPositiveLimit() {
        assertThrows(IllegalArgumentException.class, () -> new VirtualExecutorFactory(0));
    }
}
