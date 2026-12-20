package com.shiyu.ai.bootstrap.retention;

import lombok.extern.slf4j.Slf4j;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;

/**
 * 定时清理 {app.home}/data/log/history 下的历史日志：先删超过保留天数的文件，总量仍超上限时
 * 再按最后修改时间从旧到新删至上限内；目录不存在则跳过，IO 失败只记 warn 不中断调度。
 */
@Slf4j
@Service
public class LogRetentionService {

    /**
     * 保留天数、总量上限与启用开关。
     */
    private final LogRetentionProperties properties;
    /**
     * 历史日志根目录，构造时由 app.home 固定推导。
     */
    private final Path historyRoot;

    /**
     * 注入保留配置，并把历史日志根目录固定为 {app.home}/data/log/history。
     *
     * @param properties 日志保留配置（启用开关、保留天数、总量上限）。
     */
    public LogRetentionService(LogRetentionProperties properties) {
        this.properties = properties;
        this.historyRoot =
                Path.of(System.getProperty("app.home", "."), "data", "log", "history")
                        .toAbsolutePath()
                        .normalize();
   }

    /**
     * 按配置间隔（默认每小时、启动后延迟 2 分钟）触发清理；enabled 关闭时直接跳过。
     */
   @Scheduled(
           fixedDelayString = "${shiyu.retention.logs.interval-ms:3600000}",
           initialDelayString = "${shiyu.retention.logs.initial-delay-ms:120000}")
   public void scheduledCleanup() {
       if (properties.isEnabled()) {
            cleanup();
        }
    }

    void cleanup() {
        if (!Files.isDirectory(historyRoot)) return;
        try {
            List<Path> files;
            try (var stream = Files.walk(historyRoot)) {
                files =
                        stream.filter(Files::isRegularFile)
                                .sorted(Comparator.comparing(this::lastModified))
                                .toList();
            }
            Instant cutoff =
                    Instant.now().minus(Math.max(1, properties.getMaxAgeDays()), ChronoUnit.DAYS);
            for (Path file : files) {
                if (lastModified(file).isBefore(cutoff)) {
                    Files.deleteIfExists(file);
                }
            }

            files = existingFiles(files);
            long total = files.stream().mapToLong(this::size).sum();
            long limit = Math.max(0L, properties.getMaxTotalBytes());
            for (Path file : files) {
                if (total <= limit) break;
                long fileSize = size(file);
                if (Files.deleteIfExists(file)) total -= fileSize;
            }
        } catch (IOException exception) {
            log.warn("Log history cleanup failed: root={}", historyRoot, exception);
        }
    }

    private List<Path> existingFiles(List<Path> files) {
        return files.stream().filter(Files::isRegularFile).toList();
    }

    private Instant lastModified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toInstant();
        } catch (IOException exception) {
            return Instant.EPOCH;
        }
    }

    private long size(Path file) {
        try {
            return Files.size(file);
        } catch (IOException exception) {
            log.debug("读取日志文件大小失败，按 0 处理: file={}", file, exception);
            return 0L;
        }
    }
}
