package com.shiyu.ai.tooling.implementation.plugin.sandbox;

import lombok.extern.slf4j.Slf4j;

import java.security.*;
import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 为可信插件提供异常包装、显式包名检查与执行超时；不提供代码安全隔离。
 *
 * <p>隔离模型：插件回调在守护线程上执行，超时未返回会中断并抛错，插件异常不会直接
 * 拖垮宿主线程；但回调仍与宿主同进程、能访问文件、网络与系统 API——真正的代码
 * 隔离由 Worker 进程模型（{@code PluginWorkerLauncher}）提供，本类不是安全边界。
 */
@Slf4j
public class PluginSandbox {

    /** 插件回调默认最长执行时间。 */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

    /** 执行插件回调的守护线程池：超时后中断工作线程，不阻塞宿主线程池。 */
    private static final ExecutorService EXECUTOR =
            Executors.newCachedThreadPool(
                    runnable -> {
                        Thread thread = new Thread(runnable, "plugin-sandbox");
                        thread.setDaemon(true);
                        return thread;
                    });

    /**
     * allowedPackages 属性，保存当前对象中的业务数据或协作依赖。
     */
    private final Set<String> allowedPackages;
    /**
     * blockedPackages 属性，保存当前对象中的业务数据或协作依赖。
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
                        "插件尝试访问被禁止的包: pluginIdLength={}, packageNameLength={}",
                        valueLength(pluginId),
                        valueLength(targetPackage));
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
        Future<T> future = EXECUTOR.submit(callable::call);
        try {
            return future.get(effectiveTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            log.warn(
                    "插件执行超时: pluginIdLength={}, timeoutMillis={}",
                    valueLength(pluginId),
                    effectiveTimeout.toMillis());
            throw new RuntimeException("插件执行超时，请稍后重试", e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof SecurityException securityException) {
                log.error(
                        "插件沙箱拦截: pluginIdLength={}, errorType={}, errorMessageLength={}",
                        valueLength(pluginId),
                        securityException.getClass().getSimpleName(),
                        valueLength(securityException.getMessage()));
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

    private int valueLength(String value) {
        return value == null ? 0 : value.length();
    }

    /**
     * 定义 Sandbox Callable 相关的协作契约和调用边界。
     */
    @FunctionalInterface
    public interface SandboxCallable<T> {
        /**
         * 调用 Sandbox Callable 相关业务数据，并返回处理结果。
         *
         * @return 返回 Sandbox Callable 相关操作生成的结果数据。
         */
        T call() throws Exception;
    }
}
