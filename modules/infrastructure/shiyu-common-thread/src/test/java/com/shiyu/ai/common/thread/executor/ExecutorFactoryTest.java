package com.shiyu.ai.common.thread.executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.common.thread.api.PoolType;
import com.shiyu.ai.common.thread.config.ThreadingProperties;

import org.junit.jupiter.api.Test;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 验证执行器工厂：虚拟线程是真虚拟线程，平台线程工厂不再对 VIRTUAL 静默回落，池配置生效。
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
    void virtualExecutorFactoryReportsSupportOnJava21() {
        assertTrue(VirtualExecutorFactory.isSupported());
    }
}
