package com.shiyu.ai.tooling.implementation.plugin.sandbox;

import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 为可信插件提供异常包装、显式包名检查与执行超时；不提供代码安全隔离。
 *
 * <p>隔离模型：插件回调在守护线程上执行，超时未返回会中断并抛错，插件异常不会直接
 * 拖垮宿主线程；但回调仍与宿主同进程、能访问文件、网络与系统 API，本类不是
 * 安全边界——不可信插件不应启用 in-process 模式。
 *
 * <p>每个实例自有有界线程池，持有者须在生命周期结束时调用 {@link #close()}
 * （Spring Bean 经 destroyMethod、插件注册表经 shutdown 关闭）；关闭后不可再用。
 */
@Slf4j
public class PluginSandbox implements AutoCloseable {

    /** 插件回调默认最长执行时间。 */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

    /** 关闭时等待在途回调自然结束的最长时间，超时后中断。 */
    private static final Duration CLOSE_GRACE = Duration.ofSeconds(5);

    /**
     * 执行插件回调的有界守护线程池：核心 4、最大 16、队列 64、空闲 60 秒回收
     * （含核心线程，未关闭的实例闲置后也不常驻线程）。
     * 插件生命周期调用低频且多为串行，4 并发足够；忽略中断的卡死插件至多占满
     * 16 线程，饱和或关闭后新提交直接拒绝（不用 CallerRuns——调用线程直跑会
     * 失去超时强制），拒绝以 {@link RuntimeException} 抛给调用方。
     */
    private final ThreadPoolExecutor executor = newExecutor();

    private static ThreadPoolExecutor newExecutor() {
        AtomicInteger sequence = new AtomicInteger();
        ThreadPoolExecutor pool =
                new ThreadPoolExecutor(
                        4,
                        16,
                        60L,
                        TimeUnit.SECONDS,
                        new ArrayBlockingQueue<>(64),
                        runnable -> {
                            Thread thread =
                                    new Thread(
                                            runnable,
                                            "plugin-sandbox-" + sequence.incrementAndGet());
                            thread.setDaemon(true);
                            return thread;
                        },
                        new ThreadPoolExecutor.AbortPolicy());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    /**
     * 沙箱允许插件访问的包前缀白名单。
     */
    private final Set<String> allowedPackages;
    /**
     * 沙箱禁止插件访问的包前缀黑名单，优先于白名单。
     */
    private final Set<String> blockedPackages;
    /** 插件回调默认最长执行时间。 */
    private final Duration defaultTimeout;

    /**
     * {@code PluginSandbox} 创建并初始化当前类型实例。
     */
    public PluginSandbox() {
        this(DEFAULT_TIMEOUT);
    }

    /**
     * {@code PluginSandbox} 创建并初始化当前类型实例。
     *
     * @param defaultTimeout 插件回调默认最长执行时间。
     */
    public PluginSandbox(Duration defaultTimeout) {
        this.defaultTimeout =
                defaultTimeout == null || defaultTimeout.isNegative() || defaultTimeout.isZero()
                        ? DEFAULT_TIMEOUT
                        : defaultTimeout;
        this.allowedPackages =
                new HashSet<>(
                        Set.of(
                                "java.util",
                                "java.lang",
                                "java.io",
                                "org.slf4j",
                                "com.shiyu.ai.tooling.contract.plugin.spi"));
        this.blockedPackages =
                new HashSet<>(
                        Set.of(
                                "java.net",
                                "java.security",
                                "java.lang.reflect",
                                "java.nio.file",
                                "java.io.FileOutputStream"));
    }

    /** 插件沙箱权限检查 */
    public void checkPermission(String pluginId, String targetPackage) {
        for (String blocked : blockedPackages) {
            if (targetPackage.startsWith(blocked)) {
                log.warn(
                        "插件尝试访问被禁止的包: pluginId={}, packageName={}",
                        pluginId,
                        targetPackage);
                throw new SecurityException("插件 [" + pluginId + "] 不允许访问: " + targetPackage);
            }
        }
    }

    /**
     * 在守护线程执行可信插件回调；超时未返回会中断并抛错，插件异常以 {@link RuntimeException}
     * 包装后抛出，不直接拖垮宿主线程。回调仍与宿主同进程，不限制文件、网络或系统 API 访问。
     */
    public <T> T executeInSandbox(String pluginId, SandboxCallable<T> callable) {
        return executeInSandbox(pluginId, callable, defaultTimeout);
    }

    /**
     * 在守护线程执行可信插件回调，并以给定超时为界。
     *
     * @param pluginId 插件标识，仅用于日志。
     * @param callable 插件回调。
     * @param timeout 最长等待时间；超时后中断回调线程并抛 {@link RuntimeException}。
     * @return 回调返回值。
     */
    public <T> T executeInSandbox(String pluginId, SandboxCallable<T> callable, Duration timeout) {
        Duration effectiveTimeout =
                timeout == null || timeout.isNegative() || timeout.isZero()
                        ? defaultTimeout
                        : timeout;
        Future<T> future;
        try {
            future = executor.submit(callable::call);
        } catch (RejectedExecutionException e) {
            log.warn("插件执行被拒绝（沙箱已关闭或队列已满）: pluginId={}", pluginId, e);
            throw new RuntimeException("插件沙箱已关闭或执行队列已满，请稍后重试", e);
        }
        try {
            return future.get(effectiveTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            log.warn(
                    "插件执行超时: pluginId={}, timeoutMillis={}",
                    pluginId,
                    effectiveTimeout.toMillis(),
                    e);
            throw new RuntimeException("插件执行超时，请稍后重试", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof SecurityException securityException) {
                log.error("插件沙箱拦截: pluginId={}", pluginId, securityException);
                throw securityException;
            }
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new RuntimeException("插件执行异常", cause);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            throw new RuntimeException("插件执行被中断", e);
        }
    }


    /**
     * 关闭线程池：先停止接收新回调并等待在途回调至多 {@link #CLOSE_GRACE}，
     * 仍未结束则中断。幂等，重复调用无操作；关闭后 {@link #executeInSandbox}
     * 一律拒绝。
     */
    @Override
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(CLOSE_GRACE.toMillis(), TimeUnit.MILLISECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 在沙箱守护线程中执行的插件回调。
     *
     * @param <T> 回调返回值类型
     */
    @FunctionalInterface
    public interface SandboxCallable<T> {
        /**
         * 执行插件回调；抛出的异常由 executeInSandbox 按类型透传或包装。
         *
         * @return 回调结果
         * @throws Exception 回调执行失败时抛出
         */
        T call() throws Exception;
    }
}
