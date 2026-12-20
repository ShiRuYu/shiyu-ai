package com.shiyu.ai.bootstrap;

import com.shiyu.ai.bootstrap.lock.EmbeddedDataDirectoryLock;
import com.shiyu.ai.runtimeconsole.config.ConsoleBootstrapConfiguration;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 应用入口：仅扫描 bootstrap 与 composition 两个包，其余模块由 composition 自动配置装配；
 * 启动前先独占嵌入式数据目录，避免两个写实例共用同一 data 目录。
 */
@SpringBootApplication(
        scanBasePackages = {"com.shiyu.ai.bootstrap", "com.shiyu.ai.composition"})
public class ShiyuBootstrapApplication {

    /**
     * 进程级数据目录文件锁，JVM 退出时由 shutdown hook 释放。
     */
    private static EmbeddedDataDirectoryLock dataDirectoryLock;

    /**
     * 先获取数据目录锁并注册退出释放钩子，再合并控制台持久化配置启动 Spring；
     * 启动抛运行时异常时立即释放锁并原样抛出。
     *
     * @param args 命令行参数，持久化配置叠加后传入 Spring。
     */
    public static void main(String[] args) {
        dataDirectoryLock = EmbeddedDataDirectoryLock.acquire();
        Runtime.getRuntime()
                .addShutdownHook(
                        new Thread(() -> dataDirectoryLock.close(), "embedded-data-lock-release"));
        try {
            String[] applicationArgs = ConsoleBootstrapConfiguration.loadPersistedValues(args);
            SpringApplication.run(ShiyuBootstrapApplication.class, applicationArgs);
        } catch (RuntimeException exception) {
            dataDirectoryLock.close();
            throw exception;
        }
    }
}
