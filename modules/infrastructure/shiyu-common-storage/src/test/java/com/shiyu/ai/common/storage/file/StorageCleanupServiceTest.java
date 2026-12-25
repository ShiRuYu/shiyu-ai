package com.shiyu.ai.common.storage.file;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.storage.api.StorageMetadataStore;
import com.shiyu.ai.common.storage.config.StorageProperties;
import com.shiyu.ai.common.storage.file.service.FileStorageManager;
import com.shiyu.ai.common.storage.file.service.ResumableUploadService;
import com.shiyu.ai.common.storage.file.service.StorageCleanupService;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 验证定时清理保守口径：只删超过保留期（默认 7 天）且无元数据引用的对象、
 * 过期临时文件与失败对象；被引用文件与保留期内文件一律保留。
 */
@Tag("dev")
class StorageCleanupServiceTest {

    @TempDir Path tempDirectory;

    @Test
    void deletesOnlyExpiredUnreferencedFiles() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.getLocal().setPath(tempDirectory.toString());
        assertEquals(java.time.Duration.ofDays(7), properties.getCleanup().getRetention());

        Path namespace = tempDirectory.resolve("tenant/1");
        Files.createDirectories(namespace);
        Path orphan = write(namespace.resolve("old-orphan.txt"), 8);
        Path referenced = write(namespace.resolve("old-referenced.txt"), 8);
        Path young = write(namespace.resolve("young-orphan.txt"), 1);
        Path temp = write(namespace.resolve(".upload-stale.tmp"), 8);
        Path failed = write(namespace.resolve("failed.txt"), 1);

        StorageMetadataStore metadataStore = mock(StorageMetadataStore.class);
        when(metadataStore.persistent()).thenReturn(true);
        when(metadataStore.referencedObjectKeys())
                .thenReturn(
                        Optional.of(
                                Set.of("tenant/1/old-referenced.txt", "tenant/1/failed.txt")));
        when(metadataStore.findStaleFailedObjects(any()))
                .thenReturn(
                        List.of(
                                new StorageMetadataStore.StorageObjectRecord(
                                        1L,
                                        1L,
                                        null,
                                        "tenant/1/",
                                        "tenant/1/failed.txt",
                                        "local",
                                        "failed.txt",
                                        "text/plain",
                                        1L,
                                        null,
                                        "FAILED",
                                        Instant.now().minus(9, ChronoUnit.DAYS),
                                        Instant.now().minus(8, ChronoUnit.DAYS))));

        try (FileStorageManager manager = new FileStorageManager(properties)) {
            StorageCleanupService cleanup =
                    new StorageCleanupService(
                            properties,
                            provider(manager),
                            this.<ResumableUploadService>provider(null),
                            provider(metadataStore));

            StorageCleanupService.CleanupResult result = cleanup.cleanup();

            assertEquals(0, result.sessions());
            assertEquals(1, result.tempFiles());
            assertEquals(1, result.failedObjects());
            assertEquals(1, result.orphanObjects());
            assertFalse(Files.exists(orphan));
            assertFalse(Files.exists(temp));
            assertFalse(Files.exists(failed));
            assertTrue(Files.exists(referenced));
            assertTrue(Files.exists(young));
            verify(metadataStore).markObjectDeleted(1L, "tenant/1/failed.txt");
        }
    }

    @Test
    void skipsOrphanCleanupWhenReferenceSetUnavailable() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.getLocal().setPath(tempDirectory.toString());
        Path namespace = tempDirectory.resolve("tenant/1");
        Files.createDirectories(namespace);
        Path orphan = write(namespace.resolve("old-orphan.txt"), 30);

        StorageMetadataStore metadataStore = mock(StorageMetadataStore.class);
        when(metadataStore.persistent()).thenReturn(true);
        when(metadataStore.referencedObjectKeys()).thenReturn(Optional.empty());
        when(metadataStore.findStaleFailedObjects(any())).thenReturn(List.of());

        try (FileStorageManager manager = new FileStorageManager(properties)) {
            StorageCleanupService cleanup =
                    new StorageCleanupService(
                            properties,
                            provider(manager),
                            this.<ResumableUploadService>provider(null),
                            provider(metadataStore));

            StorageCleanupService.CleanupResult result = cleanup.cleanup();

            // 引用集不可得时保守跳过，宁可留孤儿也不误删
            assertEquals(0, result.orphanObjects());
            assertTrue(Files.exists(orphan));
        }
    }

    private Path write(Path path, long ageDays) throws Exception {
        Files.writeString(path, "x");
        Files.setLastModifiedTime(
                path, FileTime.from(Instant.now().minus(ageDays, ChronoUnit.DAYS)));
        return path;
    }

    @SuppressWarnings("unchecked")
    private <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
