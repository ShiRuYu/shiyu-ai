package com.shiyu.ai.common.storage.file.service;

import com.shiyu.ai.common.storage.api.StorageMetadataStore;
import com.shiyu.ai.common.storage.api.StoredFile;
import com.shiyu.ai.common.storage.config.StorageProperties;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.TenantScope;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 存储定时清理：定期清理失败/过期续传会话与孤儿分片、过期临时文件、
 * 失败对象与无元数据引用的对象文件。保留期由 shiyu.storage.cleanup.retention 配置
 * （默认 7 天），调度间隔 shiyu.storage.cleanup.interval-ms（默认 1 小时，
 * 兼容旧 shiyu.storage.upload.cleanup-interval-ms）。
 *
 * <p>保守原则：只删超过保留期且确认无引用的内容。本地根目录/S3 bucket 视为本应用专用
 * （无引用判定以本应用元数据为全集，共享 bucket 时请关闭 cleanup 或隔离 bucket）。无引用判定要求元数据仓储能给出
 * 完整引用集（落库实现）；非落库模式或引用集不可得时跳过对象文件清理，
 * 宁可留孤儿也不误删在用文件。各分项独立失败隔离，单项失败记日志不阻断其余清理，
 * 每轮日志记录各分项清理量。
 *
 * <p>不靠组件扫描装配，由 FileStorageConfiguration 显式注册；
 * shiyu.storage.cleanup.enabled=false 时不注册。
 */
@Slf4j
@RequiredArgsConstructor
public class StorageCleanupService {

    private final StorageProperties storageProperties;
    private final ObjectProvider<FileStorageManager> storageManagers;
    private final ObjectProvider<ResumableUploadService> resumableUploadServices;
    private final ObjectProvider<StorageMetadataStore> metadataStores;

    /**
     * 定时入口：默认每小时一轮、启动后 5 分钟首跑；异常只记日志不杀调度线程。
     */
    @Scheduled(
            fixedDelayString =
                    "${shiyu.storage.cleanup.interval-ms:"
                            + "${shiyu.storage.upload.cleanup-interval-ms:3600000}}",
            initialDelayString =
                    "${shiyu.storage.cleanup.initial-delay-ms:"
                            + "${shiyu.storage.upload.cleanup-initial-delay-ms:300000}}")
    public void scheduledCleanup() {
        try {
            cleanup();
        } catch (RuntimeException failure) {
            log.error("存储定时清理失败", failure);
        }
    }

    /**
     * 执行一轮清理并返回各分项清理量。保留期未配置/非正数时整轮跳过（防误删）。
     *
     * @return 本轮清理量
     */
    public CleanupResult cleanup() {
        StorageProperties.Cleanup config = storageProperties.getCleanup();
        if (config == null || !config.isEnabled()) {
            return CleanupResult.ZERO;
        }
        Duration retention = config.getRetention();
        if (retention == null || retention.isZero() || retention.isNegative()) {
            log.warn("存储清理保留期配置无效（{}），本轮跳过清理", retention);
            return CleanupResult.ZERO;
        }
        Instant cutoff = Instant.now().minus(retention);
        int sessions = cleanupSessions(cutoff, retention);
        int tempFiles = cleanupTempFiles(cutoff);
        int failedObjects = cleanupFailedObjects(cutoff);
        int orphanObjects = cleanupOrphanObjects(cutoff);
        CleanupResult result = new CleanupResult(sessions, tempFiles, failedObjects, orphanObjects);
        log.info(
                "存储定时清理完成: retention={}, sessions={}, tempFiles={},"
                        + " failedObjects={}, orphanObjects={}",
                retention,
                result.sessions(),
                result.tempFiles(),
                result.failedObjects(),
                result.orphanObjects());
        return result;
    }

    /** 失败/过期续传会话与孤儿分片目录（委托续传服务按保留期判定）。 */
    private int cleanupSessions(Instant cutoff, Duration retention) {
        ResumableUploadService service = resumableUploadServices.getIfAvailable();
        if (service == null) {
            return 0;
        }
        try {
            return service.cleanupExpiredSessions(cutoff, retention);
        } catch (RuntimeException failure) {
            log.warn("清理过期上传会话失败，下轮再试", failure);
            return 0;
        }
    }

    /** 过期临时文件（本地原子写残留 .upload-*.tmp）。 */
    private int cleanupTempFiles(Instant cutoff) {
        FileStorageManager manager = storageManagers.getIfAvailable();
        if (manager == null) {
            return 0;
        }
        try {
            return manager.deleteExpiredTempFiles(cutoff);
        } catch (IOException | RuntimeException failure) {
            log.warn("清理过期临时文件失败，下轮再试", failure);
            return 0;
        }
    }

    /**
     * 失败对象：FAILED 记录超过保留期后删文件并软删记录；
     * 文件删除失败则保留记录下轮重试，不先软删丢线索。
     */
    private int cleanupFailedObjects(Instant cutoff) {
        FileStorageManager manager = storageManagers.getIfAvailable();
        StorageMetadataStore metadataStore = metadataStores.getIfAvailable();
        if (manager == null || metadataStore == null || !metadataStore.persistent()) {
            return 0;
        }
        List<StorageMetadataStore.StorageObjectRecord> stale;
        try {
            stale = metadataStore.findStaleFailedObjects(cutoff);
        } catch (RuntimeException failure) {
            log.warn("查询失败对象清理候选失败，本轮跳过", failure);
            return 0;
        }
        if (stale == null || stale.isEmpty()) {
            return 0;
        }
        int deleted = 0;
        for (StorageMetadataStore.StorageObjectRecord record : stale) {
            try {
                manager.deleteUnreferencedObject(record.objectKey());
                TenantScope.withTenant(
                        new TenantId(record.tenantId()),
                        () -> {
                            metadataStore.markObjectDeleted(record.tenantId(), record.objectKey());
                            return null;
                        });
                deleted++;
            } catch (IOException | RuntimeException failure) {
                log.warn(
                        "清理失败对象未完成，下轮再试: objectKey={}", record.objectKey(), failure);
            }
        }
        return deleted;
    }

    /**
     * 无元数据引用对象文件：后端列举全部对象，修改时间超过保留期且不在引用集中的才删。
     * 引用集不可得（非落库/实现不支持）时整项跳过；删除前再取一次引用集复核，
     * 防候选判定后新登记的引用被误删。
     */
    private int cleanupOrphanObjects(Instant cutoff) {
        FileStorageManager manager = storageManagers.getIfAvailable();
        StorageMetadataStore metadataStore = metadataStores.getIfAvailable();
        if (manager == null || metadataStore == null || !metadataStore.persistent()) {
            return 0;
        }
        Optional<Set<String>> referenced = referencedKeys(metadataStore);
        if (referenced.isEmpty()) {
            log.debug("元数据引用集不可得，跳过无引用对象清理（保守防误删）");
            return 0;
        }
        List<StoredFile> candidates;
        try {
            candidates =
                    manager.listAll().stream()
                            .filter(file -> file.lastModified() != null)
                            .filter(file -> file.lastModified().isBefore(cutoff))
                            .filter(file -> !file.key().startsWith(".chunks/"))
                            .filter(file -> !referenced.get().contains(file.key()))
                            .toList();
        } catch (IOException | RuntimeException failure) {
            log.warn("列举存储对象做无引用清理失败，本轮跳过", failure);
            return 0;
        }
        if (candidates.isEmpty()) {
            return 0;
        }
        Optional<Set<String>> rechecked = referencedKeys(metadataStore);
        if (rechecked.isEmpty()) {
            return 0;
        }
        int deleted = 0;
        for (StoredFile candidate : candidates) {
            if (rechecked.get().contains(candidate.key())) {
                continue;
            }
            try {
                manager.deleteUnreferencedObject(candidate.key());
                deleted++;
            } catch (IOException | RuntimeException failure) {
                log.warn(
                        "删除无引用对象失败，下轮再试: objectKey={}", candidate.key(), failure);
            }
        }
        return deleted;
    }

    private Optional<Set<String>> referencedKeys(StorageMetadataStore metadataStore) {
        try {
            Optional<Set<String>> keys = metadataStore.referencedObjectKeys();
            return keys == null ? Optional.empty() : keys;
        } catch (RuntimeException failure) {
            log.warn("查询元数据引用集失败，跳过无引用对象清理", failure);
            return Optional.empty();
        }
    }

    /**
     * 一轮清理量：sessions=会话/分片目录，tempFiles=临时文件，
     * failedObjects=失败对象，orphanObjects=无引用对象文件。
     */
    public record CleanupResult(
            int sessions, int tempFiles, int failedObjects, int orphanObjects) {
        public static final CleanupResult ZERO = new CleanupResult(0, 0, 0, 0);
    }
}
