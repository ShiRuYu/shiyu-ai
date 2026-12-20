package com.shiyu.ai.bootstrap.lock;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.regex.Pattern;

/**
 * 嵌入式数据目录的进程间独占锁：在 {app.home}/data/.shiyu-write.lock 上取 FileLock，
 * 同一目录只允许一个写实例；关闭时释放锁与通道。
 */
public final class EmbeddedDataDirectoryLock implements AutoCloseable {

    /**
     * 指定应用根目录的环境变量名，优先级低于 app.home 系统属性。
     */
    private static final String APP_HOME_ENV = "APP_HOME";
    /**
     * 应用根目录系统属性名；解析后回写，供后续组件定位 data 目录。
     */
    private static final String APP_HOME_PROPERTY = "app.home";
    private static final Pattern ROOT_POM_PACKAGING =
            Pattern.compile("<packaging>\\s*pom\\s*</packaging>");

    /**
     * 锁文件通道，close 时关闭。
     */
    private final FileChannel channel;
    /**
     * 已获取的文件锁，close 时释放。
     */
    private final FileLock lock;

    private EmbeddedDataDirectoryLock(FileChannel channel, FileLock lock) {
        this.channel = channel;
        this.lock = lock;
    }

    /**
     * 解析 app.home（系统属性 > APP_HOME 环境变量 > 默认推导）并回写系统属性，创建 data 目录后
     * 对锁文件 tryLock；已被其他实例占用或 IO 失败时抛 IllegalStateException 阻止启动。
     *
     * @return 持有文件锁的实例，进程退出前须 close。
     */
    public static EmbeddedDataDirectoryLock acquire() {
        String appHome =
                resolveAppHome(
                        System.getProperty(APP_HOME_PROPERTY),
                        System.getenv(APP_HOME_ENV),
                        resolveDefaultAppHome(System.getProperty("user.dir", ".")));
        System.setProperty(APP_HOME_PROPERTY, appHome);
        Path dataRoot = Path.of(appHome, "data").toAbsolutePath().normalize();
        try {
            Files.createDirectories(dataRoot);
            FileChannel channel =
                    FileChannel.open(
                            dataRoot.resolve(".shiyu-write.lock"),
                            StandardOpenOption.CREATE,
                            StandardOpenOption.WRITE);
            FileLock lock;
            try {
                lock = channel.tryLock();
            } catch (OverlappingFileLockException exception) {
                lock = null;
            }
            if (lock == null) {
                channel.close();
                throw new IllegalStateException("数据目录已被另一个写实例占用: " + dataRoot);
            }
            return new EmbeddedDataDirectoryLock(channel, lock);
        } catch (IOException exception) {
            throw new IllegalStateException("无法锁定嵌入式数据目录: " + dataRoot, exception);
        }
    }

    static String resolveAppHome(String systemProperty, String environmentValue, String fallback) {
        if (systemProperty != null && !systemProperty.isBlank()) {
            return systemProperty;
        }
        if (environmentValue != null && !environmentValue.isBlank()) {
            return environmentValue;
        }
        return fallback == null || fallback.isBlank() ? "." : fallback;
    }

    static String resolveDefaultAppHome(String userDir) {
        if (userDir == null || userDir.isBlank()) return ".";
        Path start = Path.of(userDir).toAbsolutePath().normalize();
        Path localRuntime = start.resolve("runtime").resolve("dev");
        if (Files.isDirectory(localRuntime)) return localRuntime.toString();

        Path current = start;
        for (int depth = 0; depth < 10 && current != null; depth++) {
            Path pom = current.resolve("pom.xml");
            if (Files.isRegularFile(pom) && isRootPom(pom)) {
                Path projectRuntime = current.resolve("runtime").resolve("dev");
                return Files.isDirectory(projectRuntime) ? projectRuntime.toString() : userDir;
            }
            current = current.getParent();
        }
        return userDir;
    }

    private static boolean isRootPom(Path pom) {
        try {
            return ROOT_POM_PACKAGING.matcher(Files.readString(pom)).find();
        } catch (IOException ignored) {
            return false;
        }
    }

    /**
     * 释放文件锁并关闭锁文件通道；两步各自吞掉 IOException，收尾不抛异常。
     */
    @Override
    public void close() {
        try {
            lock.release();
        } catch (IOException ignored) {
        }
        try {
            channel.close();
        } catch (IOException ignored) {
        }
    }
}
