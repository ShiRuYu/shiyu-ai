package com.shiyu.ai.common.storage.backup;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.foundation.jdbc.JdbcDialect;
import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * 嵌入式备份服务：用 H2 的 {@code BACKUP TO} 做数据库一致性快照并打包数据目录。
 * 仅适用于 H2 部署；非 H2（MySQL/PostgreSQL 等）部署定时任务直接跳过（只警告一次，
 * 不再每小时必失败刷 error 日志），手动备份明确报错，数据库备份应改走外部工具
 * （mysqldump/pg_dump 等）。不靠组件扫描装配，由 FileStorageConfiguration 显式注册。
 */
public class EmbeddedBackupService {

    /** 备份调度与文件统计日志。 */
    private static final Logger log = LoggerFactory.getLogger(EmbeddedBackupService.class);

    /**
     * JDBC 模板，备份时导出数据库表数据。
     */
    private final JdbcTemplate jdbcTemplate;
    /**
     * 应用数据根目录，备份的数据来源。
     */
    private final Path dataRoot;
    /**
     * 备份文件根目录，小时/日备份按子目录存放。
     */
    private final Path backupRoot;
    /**
     * 嵌入式备份开关，关闭时不调度也不执行备份。
     */
    private final boolean enabled;
    /**
     * 小时备份保留份数，超出后清理最旧的。
     */
    private final int hourlyRetention;
    /**
     * 日备份保留份数，超出后清理最旧的。
     */
    private final int dailyRetention;
    /**
     * 备份总容量上限（字节），超出后按旧到新清理。
     */
    private final long maxTotalBytes;
    /**
     * 备份清单贡献者，各域登记需纳入备份的数据。
     */
    private final List<BackupManifestContributor> manifestContributors;
    /** 数据库种类缓存（懒探测）；null 表示尚未探测。 */
    private volatile JdbcDialect.Kind databaseKind;
    /** 非 H2 跳过警告是否已打过，避免定时任务每小时重复刷日志。 */
    private volatile boolean nonH2WarningLogged;

    /**
     * {@code EmbeddedBackupService} 创建并初始化当前类型实例。
     *
     * @param jdbcTemplate JDBC 模板
     * @param dataDir 数据目录
     * @param backupDir 备份目录
     * @param enabled 是否启用
     * @param hourlyRetention 小时备份保留份数
     * @param dailyRetention 日备份保留份数
     * @param maxTotalBytes 备份总容量上限（字节）
     * @param manifestContributors 备份清单贡献者列表
     */
    public EmbeddedBackupService(
            JdbcTemplate jdbcTemplate,
            @Value("${shiyu.storage.data-dir:${app.home}/data}") String dataDir,
            @Value("${shiyu.storage.backup.directory:${app.home}/data/backups}") String backupDir,
            @Value("${shiyu.storage.backup.enabled:true}") boolean enabled,
            @Value("${shiyu.storage.backup.hourly-retention:24}") int hourlyRetention,
            @Value("${shiyu.storage.backup.daily-retention:30}") int dailyRetention,
            @Value("${shiyu.storage.backup.max-total-bytes:21474836480}") long maxTotalBytes,
            ObjectProvider<BackupManifestContributor> manifestContributors) {
        this.jdbcTemplate = jdbcTemplate;
        this.dataRoot = resolve(dataDir);
        this.backupRoot = resolve(backupDir);
        this.enabled = enabled;
        this.hourlyRetention = Math.max(0, hourlyRetention);
        this.dailyRetention = Math.max(0, dailyRetention);
        this.maxTotalBytes = Math.max(0, maxTotalBytes);
        this.manifestContributors = manifestContributors.orderedStream().toList();
   }

    /**
     * {@code scheduledBackup} 执行当前类型定义的业务操作。
     */
   @Scheduled(
           fixedDelayString = "${shiyu.storage.backup.interval-ms:3600000}",
           initialDelayString = "${shiyu.storage.backup.initial-delay-ms:300000}")
   public void scheduledBackup() {
       if (!enabled) return;
       if (!isH2Database()) {
           // 非 H2 部署 BACKUP TO 必然失败：跳过并只警告一次，不刷 error 日志
           if (!nonH2WarningLogged) {
               nonH2WarningLogged = true;
               log.warn(
                       "嵌入式备份仅支持 H2，当前数据库为 {}，定时备份已跳过；"
                               + "请用外部工具备份数据库，或配置 shiyu.storage.backup.enabled=false",
                       databaseKind());
           }
           return;
       }
        try {
            backup();
            cleanupBackups();
        } catch (RuntimeException exception) {
            // A failed scheduled backup must not stop Spring's scheduler thread.
            log.error("Scheduled embedded backup failed", exception);
        }
    }

    /**
     * {@code backup} 执行当前类型定义的业务操作。
     *
     * @return 返回当前操作产生的结果。
     */
    public BackupResult backup() {
        // 手动触发与定时调度同一开关：enabled=false 时手动备份也拒绝，
        // 不能绕过配置在已关闭备份的部署上写盘。
        if (!enabled) {
            throw new ServiceException("嵌入式备份未启用");
        }
        if (jdbcTemplate == null) {
            throw new ServiceException("嵌入式备份不可用：未配置数据源");
        }
        if (!isH2Database()) {
            throw new ServiceException(
                    "嵌入式备份仅支持 H2 数据库，当前为 " + databaseKind() + "，请使用外部备份工具");
        }
        String timestamp =
                DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(OffsetDateTime.now());
        // 临时名带 UUID：同秒并发（手动+定时）不互相截断；且不匹配
        // shiyu-backup-*.zip 保留清理口径，未完成快照不会被当成可用备份。
        String unique = timestamp + "-" + UUID.randomUUID();
        Path h2Backup = backupRoot.resolve(".h2-" + unique + ".zip");
        Path tempSnapshot = backupRoot.resolve(".shiyu-backup-" + unique + ".tmp");
        Path snapshot = backupRoot.resolve("shiyu-backup-" + timestamp + ".zip");
        try {
            Files.createDirectories(backupRoot);
            jdbcTemplate.execute("BACKUP TO '" + sqlPath(h2Backup) + "'");
            try (ZipOutputStream output =
                    new ZipOutputStream(
                            new BufferedOutputStream(Files.newOutputStream(tempSnapshot)))) {
                addFile(output, h2Backup, "database/h2-backup.zip");
                addTree(output, dataRoot.resolve("files"), "files");
                addTree(output, dataRoot.resolve("models"), "models");
                addTree(output, dataRoot.resolve("index"), "index");
                addText(
                        output,
                        "manifest.properties",
                        "createdAt="
                                + OffsetDateTime.now()
                                + "\n"
                                + "formatVersion=1\n"
                                + "database=H2-MVStore\n"
                                + domainManifest());
            } finally {
                Files.deleteIfExists(h2Backup);
            }
            // 原子落名：写一半崩溃只留 .tmp 残留，不会出现同名截断 zip
            // 被 restoreCheck/保留清理当成完整备份；同秒重跑覆盖旧快照。
            moveAtomically(tempSnapshot, snapshot);
            return new BackupResult(
                    snapshot.getFileName().toString(),
                    Files.size(snapshot),
                    OffsetDateTime.now().toString());
        } catch (Exception exception) {
            deleteQuietly(tempSnapshot);
            deleteQuietly(h2Backup);
            throw new ServiceException("创建嵌入式备份失败", exception);
        }
    }

    private void moveAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(
                    source,
                    target,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // 清理失败的残留为 .tmp/.h2- 临时名，不影响可用备份口径
        }
    }

    /**
     * {@code restoreCheck} 执行当前类型定义的业务操作。
     *
     * @param fileName 文件名
     *
     * @return 返回当前操作产生的结果。
     */
    public RestoreCheckResult restoreCheck(String fileName) {
        if (fileName == null || !fileName.equals(Path.of(fileName).getFileName().toString())) {
            throw new ServiceException("备份文件名非法");
        }
        Path snapshot = backupRoot.resolve(fileName).normalize();
        if (!snapshot.startsWith(backupRoot) || !Files.isRegularFile(snapshot)) {
            throw new ServiceException("备份文件不存在");
        }
        List<String> errors = new ArrayList<>();
        boolean database = false;
        boolean manifest = false;
        long entries = 0;
        try (ZipFile zip = new ZipFile(snapshot.toFile(), StandardCharsets.UTF_8)) {
            var iterator = zip.entries();
            while (iterator.hasMoreElements()) {
                ZipEntry entry = iterator.nextElement();
                entries++;
                database |= "database/h2-backup.zip".equals(entry.getName());
                manifest |= "manifest.properties".equals(entry.getName());
                try (var input = zip.getInputStream(entry)) {
                    input.transferTo(java.io.OutputStream.nullOutputStream());
                }
            }
        } catch (IOException exception) {
            errors.add("无法读取备份文件");
        }
        if (!database) errors.add("缺少 H2 一致性备份");
        if (!manifest) errors.add("缺少备份清单");
        return new RestoreCheckResult(errors.isEmpty(), entries, errors);
    }

    private String domainManifest() {
        StringBuilder manifest = new StringBuilder();
        for (BackupManifestContributor contributor : manifestContributors) {
            String contribution = contributor.contribute();
            if (contribution != null && !contribution.isBlank()) {
                manifest.append(contribution);
                if (!contribution.endsWith("\n")) manifest.append('\n');
            }
        }
        return manifest.toString();
    }

    /** Applies count and total-capacity retention to completed snapshots only. */
    void cleanupBackups() {
        try {
            Files.createDirectories(backupRoot);
            List<Path> backups;
            try (var paths = Files.list(backupRoot)) {
                backups =
                        paths.filter(Files::isRegularFile)
                                .filter(
                                        path ->
                                                path.getFileName()
                                                        .toString()
                                                        .startsWith("shiyu-backup-"))
                                .filter(path -> path.getFileName().toString().endsWith(".zip"))
                                .sorted(Comparator.comparing(this::lastModified).reversed())
                                .toList();
            }
            Set<Path> keep = new HashSet<>();
            backups.stream().limit(hourlyRetention).forEach(keep::add);
            Set<LocalDate> dailyDays = new HashSet<>();
            for (Path backup : backups) {
                LocalDate day = lastModified(backup).atZone(ZoneId.systemDefault()).toLocalDate();
                if (dailyDays.size() < dailyRetention && dailyDays.add(day)) keep.add(backup);
            }
            // 保留数配 0（或小时/日均为 0）的保护：至少留最新一份，
            // 清理不能把备份删光——0 应理解为不额外保留，而非不要备份。
            if (keep.isEmpty() && !backups.isEmpty()) {
                keep.add(backups.get(0));
            }
            for (Path backup : backups) {
                if (!keep.contains(backup)) Files.deleteIfExists(backup);
            }
            if (maxTotalBytes <= 0) return;
            List<Path> remaining;
            try (var paths = Files.list(backupRoot)) {
                remaining =
                        paths.filter(Files::isRegularFile)
                                .filter(
                                        path ->
                                                path.getFileName()
                                                        .toString()
                                                        .startsWith("shiyu-backup-"))
                                .filter(path -> path.getFileName().toString().endsWith(".zip"))
                                .sorted(Comparator.comparing(this::lastModified))
                                .toList();
            }
            long total = remaining.stream().mapToLong(this::size).sum();
            // remaining 按修改时间升序，最后一项为最新：容量清理同样不删光，
            // 单份备份本身超上限时保留它（超限可观测，删光不可恢复）。
            for (int index = 0; index < remaining.size() - 1; index++) {
                if (total <= maxTotalBytes) break;
                Path backup = remaining.get(index);
                long size = size(backup);
                if (Files.deleteIfExists(backup)) total -= size;
            }
        } catch (IOException exception) {
            throw new ServiceException("清理备份失败", exception);
        }
    }

    /**
     * {@code status} 执行当前类型定义的业务操作。
     *
     * @return 返回当前操作产生的结果。
     */
    public Map<String, Object> status() {
        try {
            Files.createDirectories(dataRoot);
            var store = Files.getFileStore(dataRoot);
            return Map.of(
                    "dataRoot", dataRoot.toString(),
                    "usableBytes", store.getUsableSpace(),
                    "totalBytes", store.getTotalSpace(),
                    "singleWriter", true,
                    "database", databaseKind().name(),
                    "backupSupported", isH2Database());
        } catch (IOException exception) {
            throw new ServiceException("读取嵌入式运行状态失败", exception);
        }
    }

    private boolean isH2Database() {
        return databaseKind() == JdbcDialect.Kind.H2;
    }

    /**
     * 探测数据库种类并缓存。无数据源/探测失败时按 H2 处理（嵌入式默认部署，
     * 且保持原有行为：真失败会在执行 BACKUP 时以备份失败形式暴露）；
     * 能探测到 MySQL/PostgreSQL/未知产品时如实返回，定时备份据此跳过。
     */
    private JdbcDialect.Kind databaseKind() {
        JdbcDialect.Kind kind = databaseKind;
        if (kind == null) {
            kind = detectDatabaseKind();
            databaseKind = kind;
        }
        return kind;
    }

    private JdbcDialect.Kind detectDatabaseKind() {
        if (jdbcTemplate == null || jdbcTemplate.getDataSource() == null) {
            return JdbcDialect.Kind.H2;
        }
        try {
            return JdbcDialect.detect(jdbcTemplate).kind();
        } catch (RuntimeException detectionFailure) {
            log.warn("探测数据库种类失败，按 H2 处理嵌入式备份", detectionFailure);
            return JdbcDialect.Kind.H2;
        }
    }

    private void addTree(ZipOutputStream output, Path root, String prefix) throws IOException {
        if (!Files.isDirectory(root)) return;
        try (var paths = Files.walk(root)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                addFile(
                        output,
                        path,
                        prefix + "/" + root.relativize(path).toString().replace('\\', '/'));
            }
        }
    }

    private void addFile(ZipOutputStream output, Path source, String entryName) throws IOException {
        output.putNextEntry(new ZipEntry(entryName));
        try (var input = new BufferedInputStream(Files.newInputStream(source))) {
            input.transferTo(output);
        }
        output.closeEntry();
    }

    private void addText(ZipOutputStream output, String name, String content) throws IOException {
        output.putNextEntry(new ZipEntry(name));
        output.write(content.getBytes(StandardCharsets.UTF_8));
        output.closeEntry();
    }

    private Path resolve(String configured) {
        return Path.of(configured.replace("${app.home}", System.getProperty("app.home", ".")))
                .toAbsolutePath()
                .normalize();
    }

    private String sqlPath(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/').replace("'", "''");
    }

    private java.time.Instant lastModified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toInstant();
        } catch (IOException exception) {
            return java.time.Instant.EPOCH;
        }
    }

    private long size(Path path) {
        try {
            return Files.size(path);
        } catch (IOException exception) {
            log.debug("读取备份文件大小失败，按 0 处理: path={}", path, exception);
            return 0L;
        }
    }

    /**
     * {@code BackupResult} 封装平台基础设施模块中不可变的结构化数据，并作为相关操作之间的值对象。
     * @param fileName 文件名，表示该记录组件承载的数据。
     * @param size 大小，表示该记录组件承载的数据。
     * @param createdAt 创建时间，表示该记录组件承载的数据。
     */
    public record BackupResult(String fileName, long size, String createdAt) {}

    /**
     * {@code RestoreCheckResult} 封装平台基础设施模块中不可变的结构化数据，并作为相关操作之间的值对象。
     * @param valid 是否有效，表示该记录组件承载的数据。
     * @param entries entries 属性，表示该记录组件承载的数据。
     * @param errors 错误列表，表示该记录组件承载的数据。
     */
    public record RestoreCheckResult(boolean valid, long entries, List<String> errors) {}
}
