package com.shiyu.ai.common.thread.executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 验证 SafeExecutorService 的 submit 走兜底 Future（失败仍进 Future、结果不变），
 * 以及拒绝策略包装只加日志不改语义。
 */
class SafeExecutorServiceTest {

    @Test
    void submitCallableReturnsResultAndFailureStaysInFuture() throws Exception {
        SafeExecutorService executor =
                new SafeExecutorService(Executors.newSingleThreadExecutor());
        try {
            Callable<String> ok = () -> "ok";
            assertEquals("ok", executor.submit(ok).get(5, TimeUnit.SECONDS));

            Callable<String> failing =
                    () -> {
                        throw new IllegalStateException("boom");
                    };
            Future<String> future = executor.submit(failing);
            ExecutionException error =
                    assertThrows(
                            ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
            assertEquals("boom", error.getCause().getMessage());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void submitRunnableWithResultAndPlainRunnable() throws Exception {
        SafeExecutorService executor =
                new SafeExecutorService(Executors.newSingleThreadExecutor());
        try {
            AtomicBoolean ran = new AtomicBoolean();
            assertEquals(
                    "preset",
                    executor.submit(() -> ran.set(true), "preset").get(5, TimeUnit.SECONDS));
            assertTrue(ran.get());
            executor.submit(() -> {}).get(5, TimeUnit.SECONDS);

            Future<?> failing =
                    executor.submit(
                            () -> {
                                throw new IllegalArgumentException("bad");
                            });
            ExecutionException error =
                    assertThrows(
                            ExecutionException.class, () -> failing.get(5, TimeUnit.SECONDS));
            assertEquals("bad", error.getCause().getMessage());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void loggingRejectionHandlerKeepsDelegateSemantics() {
        ThreadPoolExecutor pool =
                new ThreadPoolExecutor(
                        1,
                        1,
                        0L,
                        TimeUnit.MILLISECONDS,
                        new java.util.concurrent.ArrayBlockingQueue<>(1));
        try {
            AtomicBoolean callerRan = new AtomicBoolean();
            new LoggingRejectedExecutionHandler(
                            "test-pool", new ThreadPoolExecutor.CallerRunsPolicy())
                    .rejectedExecution(() -> callerRan.set(true), pool);
            assertTrue(callerRan.get());

            assertThrows(
                    RejectedExecutionException.class,
                    () ->
                            new LoggingRejectedExecutionHandler(
                                            "test-pool", new ThreadPoolExecutor.AbortPolicy())
                                    .rejectedExecution(() -> {}, pool));

            // Discard 仍静默丢弃任务本身，但包装层已记饱和日志。
            new LoggingRejectedExecutionHandler(
                            "test-pool", new ThreadPoolExecutor.DiscardPolicy())
                    .rejectedExecution(
                            () -> {
                                throw new AssertionError("discarded task must not run");
                            },
                            pool);
        } finally {
            pool.shutdownNow();
        }
    }
}
