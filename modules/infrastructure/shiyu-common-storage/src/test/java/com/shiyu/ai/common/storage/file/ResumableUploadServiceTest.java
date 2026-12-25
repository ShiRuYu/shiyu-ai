package com.shiyu.ai.common.storage.file;
import com.shiyu.ai.common.storage.file.port.ResumableUploadHandler;
import com.shiyu.ai.common.storage.file.service.ResumableUploadService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shiyu.ai.common.foundation.exception.ServiceException;
import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;
import com.shiyu.ai.kernel.context.TenantId;
import com.shiyu.ai.kernel.context.UserId;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Properties;

/**
 * 验证分片续传服务：缺租户/缺用户被拒、建会话失败隐藏本地细节、过期持久会话与本地孤儿清理、持久模式状态只存 DB 且标题存附属文件、登记失败落通用错误。
 */
class ResumableUploadServiceTest {

    @TempDir Path tempDirectory;

    @Test
    void rejectsMissingTenantBeforeStartingUpload() {
        StorageProperties properties = new StorageProperties();
        properties.setType("local");
        properties.getLocal().setPath(tempDirectory.resolve("uploads").toString());
        ResumableUploadService service =
                new ResumableUploadService(
                        properties,
                        mock(ObjectStorage.class),
                        mock(ContentSecurityScanner.class),
                        mock(ResumableUploadHandler.class),
                        mock(StorageMetadataStore.class));

        assertThrows(
                RuntimeException.class,
                () ->
                        service.begin(
                                null,
                                1L,
                                new ResumableUploadService.BeginRequest(
                                        "example.txt", "text/plain", 1L, null, null)));
    }

    @Test
    void hidesLocalStorageDetailsWhenCreatingUploadSessionFails() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.setType("local");
        Path configuredFile = tempDirectory.resolve("storage-secret-path");
        Files.writeString(configuredFile, "not a directory");
        properties.getLocal().setPath(configuredFile.toString());
        ResumableUploadHandler handler = mock(ResumableUploadHandler.class);
        when(handler.namespace(any(), any())).thenReturn("tenant/1/knowledge/1");
        ResumableUploadService service =
                new ResumableUploadService(
                        properties,
                        mock(ObjectStorage.class),
                        mock(ContentSecurityScanner.class),
                        handler,
                        mock(StorageMetadataStore.class));
        ResumableUploadHandler.UploadActor actor =
                new ResumableUploadHandler.UploadActor(
                        new TenantId(1L), new UserId(2L), null, false);

        ServiceException failure =
                assertThrows(
                        ServiceException.class,
                        () ->
                                service.begin(
                                        actor,
                                        1L,
                                        new ResumableUploadService.BeginRequest(
                                                "example.txt", "text/plain", 1L, null, null)));

        assertEquals("创建上传会话失败", failure.getMessage());
    }

    @Test
    void rejectsUploadActorWithoutAUser() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new ResumableUploadHandler.UploadActor(new TenantId(1L), null, null, false));
    }

    @Test
    void removesExpiredPersistentSessionsAndLocalOrphans() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.setType("local");
        properties.getLocal().setPath(tempDirectory.resolve("uploads").toString());
        Path chunkRoot = tempDirectory.resolve("uploads/.chunks");

        Path persistedSession = chunkRoot.resolve("persisted-session");
        Files.createDirectories(persistedSession);
        Files.writeString(persistedSession.resolve("part-0"), "expired");

        Path orphanSession = chunkRoot.resolve("orphan-session");
        Files.createDirectories(orphanSession);
        Properties metadata = new Properties();
        metadata.setProperty("expiresAt", Instant.now().minusSeconds(60).toString());
        try (var output = Files.newOutputStream(orphanSession.resolve("metadata.properties"))) {
            metadata.store(output, "expired upload");
        }

        StorageMetadataStore metadataStore = mock(StorageMetadataStore.class);
        StorageMetadataStore.UploadSessionRecord expired =
                new StorageMetadataStore.UploadSessionRecord(
                        "persisted-session",
                        1L,
                        1L,
                        "tenant/1/knowledge/1",
                        "expired.txt",
                        "text/plain",
                        7L,
                        null,
                        1,
                        "UPLOADING",
                        persistedSession.toString(),
                        Instant.now().minusSeconds(60));
        when(metadataStore.findExpiredUploadSessions(any())).thenReturn(List.of(expired));

        ResumableUploadService service =
                new ResumableUploadService(
                        properties,
                        mock(ObjectStorage.class),
                        mock(ContentSecurityScanner.class),
                        mock(ResumableUploadHandler.class),
                        metadataStore);

        service.cleanupExpiredSessions();

        assertFalse(Files.exists(persistedSession));
        assertFalse(Files.exists(orphanSession));
        verify(metadataStore).deleteUploadSession("persisted-session");
    }

    @Test
    void persistentModeKeepsSessionStateOnlyInDatabaseAndTitleInSidecar() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.setType("local");
        properties.getLocal().setPath(tempDirectory.resolve("uploads").toString());

        StorageMetadataStore metadataStore = mock(StorageMetadataStore.class);
        when(metadataStore.persistent()).thenReturn(true);
        java.util.concurrent.atomic.AtomicReference<StorageMetadataStore.CreateUploadSession>
                created = new java.util.concurrent.atomic.AtomicReference<>();
        when(metadataStore.createUploadSession(any()))
                .thenAnswer(
                        invocation -> {
                            created.set(invocation.getArgument(0));
                            return 1L;
                        });
        when(metadataStore.findUploadSession(eq(1L), any()))
                .thenAnswer(
                        invocation -> {
                            StorageMetadataStore.CreateUploadSession command = created.get();
                            return java.util.Optional.of(
                                    new StorageMetadataStore.UploadSessionRecord(
                                            command.sessionId(),
                                            command.tenantId(),
                                            command.spaceId(),
                                            command.namespace(),
                                            command.fileName(),
                                            command.contentType(),
                                            command.expectedSize(),
                                            command.expectedChecksum(),
                                            command.totalChunks(),
                                            "UPLOADING",
                                            command.tempPath(),
                                            command.expiresAt()));
                        });
        when(metadataStore.uploadedChunks(any())).thenReturn(List.of(0));
        when(metadataStore.transitionUploadSessionStatus(
                        any(), eq("UPLOADING"), eq("COMPLETING"), eq(null)))
                .thenReturn(true);

        ObjectStorage storage = mock(ObjectStorage.class);
        when(storage.put(any(), any(), any(), any(Long.class), any()))
                .thenReturn(
                        new ObjectStorage.StoredObject(
                                "object-key", "example.txt", "text/plain", 4, "local"));
        ResumableUploadHandler uploadHandler = mock(ResumableUploadHandler.class);
        when(uploadHandler.namespace(any(), eq(7L))).thenReturn("tenant/1/knowledge/7");
        java.util.concurrent.atomic.AtomicReference<ResumableUploadHandler.UploadRegistration>
                registration = new java.util.concurrent.atomic.AtomicReference<>();
        when(uploadHandler.register(any(), any()))
                .thenAnswer(
                        invocation -> {
                            registration.set(invocation.getArgument(1));
                            return new ResumableUploadHandler.RegistrationResult(
                                    "example.txt", false);
                        });

        ResumableUploadService service =
                new ResumableUploadService(
                        properties,
                        storage,
                        mock(ContentSecurityScanner.class),
                        uploadHandler,
                        metadataStore);
        ResumableUploadHandler.UploadActor actor =
                new ResumableUploadHandler.UploadActor(
                        new TenantId(1L), new UserId(2L), null, false);

        ResumableUploadService.UploadSession session =
                service.begin(
                        actor,
                        7L,
                        new ResumableUploadService.BeginRequest(
                                "example.txt", "text/plain", 4L, null, "我的标题"));

        // 本地附属文件只存 DB 无此列的 title，不再与 DB 重叠保存会话字段
        Path sidecar =
                tempDirectory
                        .resolve("uploads/.chunks")
                        .resolve(session.sessionId())
                        .resolve("metadata.properties");
        Properties sidecarProperties = new Properties();
        try (var input = Files.newInputStream(sidecar)) {
            sidecarProperties.load(input);
        }
        assertEquals(java.util.Set.of("title"), sidecarProperties.stringPropertyNames());
        assertEquals("我的标题", sidecarProperties.getProperty("title"));

        service.writeChunk(actor, session.sessionId(), 0, 1, "data".getBytes());
        // 分片进度以 DB 记录为准
        assertEquals(List.of(0), service.status(actor, session.sessionId()).uploadedChunks());

        service.complete(actor, session.sessionId());
        assertEquals("我的标题", registration.get().title());
        verify(metadataStore).markChunkUploaded(eq(session.sessionId()), eq(0), eq(4L), any());
        verify(metadataStore)
                .updateUploadSessionStatus(eq(session.sessionId()), eq("COMPLETED"), eq(null));
    }

    @Test
    void storesGenericFailureWhenRegistrationFailsAfterObjectUpload() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.setType("local");
        properties.getLocal().setPath(tempDirectory.resolve("uploads").toString());
        String id = "1234567890123456";
        Path directory = tempDirectory.resolve("uploads/.chunks").resolve(id);
        Files.createDirectories(directory);
        Properties metadata = new Properties();
        metadata.setProperty("title", "");
        try (var output = Files.newOutputStream(directory.resolve("metadata.properties"))) {
            metadata.store(output, "test");
        }
        Files.writeString(directory.resolve("part-0"), "data");

        ObjectStorage storage = mock(ObjectStorage.class);
        ContentSecurityScanner scanner = mock(ContentSecurityScanner.class);
        ResumableUploadHandler uploadHandler = mock(ResumableUploadHandler.class);
        StorageMetadataStore metadataStore = mock(StorageMetadataStore.class);
        when(metadataStore.persistent()).thenReturn(true);
        when(metadataStore.transitionUploadSessionStatus(
                        any(), eq("UPLOADING"), eq("COMPLETING"), eq(null)))
                .thenReturn(true);
        when(metadataStore.findUploadSession(1L, id))
                .thenReturn(
                        java.util.Optional.of(
                                new StorageMetadataStore.UploadSessionRecord(
                                        id,
                                        1L,
                                        7L,
                                        "tenant/1/knowledge/7",
                                        "example.txt",
                                        "text/plain",
                                        4L,
                                        "",
                                        1,
                                        "UPLOADING",
                                        directory.toString(),
                                        Instant.now().plusSeconds(3600))));
        when(storage.put(any(), any(), any(), any(Long.class), any()))
                .thenReturn(
                        new ObjectStorage.StoredObject(
                                "object-key", "example.txt", "text/plain", 4, "local"));
        doThrow(new IllegalStateException("database password=secret"))
                .when(uploadHandler)
                .register(any(), any());

        ResumableUploadService service =
                new ResumableUploadService(
                        properties, storage, scanner, uploadHandler, metadataStore);
        ResumableUploadHandler.UploadActor actor =
                new ResumableUploadHandler.UploadActor(
                        new TenantId(1L), new UserId(2L), null, false);

        assertThrows(IllegalStateException.class, () -> service.complete(actor, id));
        verify(metadataStore).updateUploadSessionStatus(eq(id), eq("FAILED"), eq("上传文件失败"));
    }

    @Test
    void nonPersistentSessionAllowsNullSpaceIdAndRejectsSecondComplete() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.setType("local");
        properties.getLocal().setPath(tempDirectory.resolve("uploads").toString());

        ObjectStorage storage = mock(ObjectStorage.class);
        when(storage.put(any(), any(), any(), any(Long.class), any()))
                .thenReturn(
                        new ObjectStorage.StoredObject(
                                "object-key", "example.txt", "text/plain", 4, "local"));
        ResumableUploadHandler handler = mock(ResumableUploadHandler.class);
        when(handler.namespace(any(), any())).thenReturn("tenant/1/files");
        when(handler.register(any(), any()))
                .thenReturn(new ResumableUploadHandler.RegistrationResult("ok", false));

        ResumableUploadService service =
                new ResumableUploadService(
                        properties,
                        storage,
                        mock(ContentSecurityScanner.class),
                        handler,
                        NoopStorageMetadataStore.INSTANCE);
        ResumableUploadHandler.UploadActor actor =
                new ResumableUploadHandler.UploadActor(
                        new TenantId(1L), new UserId(2L), null, false);

        // spaceId 为 null 不能 NPE（非持久化模式曾在写 properties 时 toString 空指针）
        ResumableUploadService.UploadSession session =
                service.begin(
                        actor,
                        null,
                        new ResumableUploadService.BeginRequest(
                                "example.txt", "text/plain", 4L, null, null));
        assertEquals(null, session.spaceId());
        service.writeChunk(actor, session.sessionId(), 0, 1, "data".getBytes());
        service.complete(actor, session.sessionId());
        // 已完成会话不可二次 complete、不可再写分片
        assertThrows(
                ServiceException.class, () -> service.complete(actor, session.sessionId()));
        assertThrows(
                ServiceException.class,
                () -> service.writeChunk(actor, session.sessionId(), 0, 1, "data".getBytes()));
    }

    @Test
    void failedSessionCannotBeWrittenOrCompletedAgain() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.setType("local");
        properties.getLocal().setPath(tempDirectory.resolve("uploads").toString());

        ObjectStorage storage = mock(ObjectStorage.class);
        when(storage.put(any(), any(), any(), any(Long.class), any()))
                .thenReturn(
                        new ObjectStorage.StoredObject(
                                "object-key", "example.txt", "text/plain", 4, "local"));
        ResumableUploadHandler handler = mock(ResumableUploadHandler.class);
        when(handler.namespace(any(), any())).thenReturn("tenant/1/files");
        doThrow(new IllegalStateException("register failed")).when(handler).register(any(), any());

        ResumableUploadService service =
                new ResumableUploadService(
                        properties,
                        storage,
                        mock(ContentSecurityScanner.class),
                        handler,
                        NoopStorageMetadataStore.INSTANCE);
        ResumableUploadHandler.UploadActor actor =
                new ResumableUploadHandler.UploadActor(
                        new TenantId(1L), new UserId(2L), null, false);

        ResumableUploadService.UploadSession session =
                service.begin(
                        actor,
                        null,
                        new ResumableUploadService.BeginRequest(
                                "example.txt", "text/plain", 4L, null, null));
        service.writeChunk(actor, session.sessionId(), 0, 1, "data".getBytes());
        assertThrows(
                IllegalStateException.class, () -> service.complete(actor, session.sessionId()));
        // FAILED 是终态：二次 complete 不能覆盖、不能再写分片
        assertThrows(
                ServiceException.class, () -> service.complete(actor, session.sessionId()));
        assertThrows(
                ServiceException.class,
                () -> service.writeChunk(actor, session.sessionId(), 0, 1, "data".getBytes()));
        // 登记失败时刚写入对象已被补偿删除
        verify(storage).delete("object-key");
    }
}
