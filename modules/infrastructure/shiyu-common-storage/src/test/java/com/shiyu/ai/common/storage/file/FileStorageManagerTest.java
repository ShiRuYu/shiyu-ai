package com.shiyu.ai.common.storage.file;
import com.shiyu.ai.common.storage.file.service.FileStorageManager;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.config.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/**
 * 验证文件存储管理器选型：默认本地、未知类型被拒、选外部 provider 须有配置、三种 S3 兼容 provider 均可创建。
 */
@Tag("dev")
@Tag("prod")
class FileStorageManagerTest {

    @TempDir Path tempDirectory;

    @Test
    void shouldUseLocalStorageByDefault() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.getLocal().setPath(tempDirectory.toString());

        try (FileStorageManager manager = new FileStorageManager(properties)) {
            assertEquals("local", manager.type());
            assertTrue(manager.list("tenant/1").isEmpty());
        }
    }

    @Test
    void shouldRejectUnsupportedStorageType() {
        StorageProperties properties = new StorageProperties();
        properties.setType("ftp");

        assertThrows(IllegalStateException.class, () -> new FileStorageManager(properties));
    }

    @Test
    void shouldRequireSelectedExternalProviderConfiguration() {
        StorageProperties properties = new StorageProperties();
        properties.setType("minio");

        assertThrows(IllegalStateException.class, () -> new FileStorageManager(properties));
    }

    @Test
    void shouldCreateAllSupportedS3CompatibleProviders() throws Exception {
        for (String type : new String[] {"s3", "minio", "aliyun-oss", "tencent-cos"}) {
            StorageProperties properties = new StorageProperties();
            properties.setType(type);
            StorageProperties.S3Provider provider = new StorageProperties.S3Provider();
            provider.setEndpoint("http://127.0.0.1:9001");
            provider.setBucket("test-bucket");
            provider.setAccessKey("test-access-key");
            provider.setSecretKey("test-secret-key");
            properties.getProviders().put(type, provider);

            try (FileStorageManager manager = new FileStorageManager(properties)) {
                assertEquals(type, manager.type());
            }
        }
    }

    @Test
    void uploadCompensatesStoredFileWhenMetadataRegistrationThrows() throws Exception {
        StorageProperties properties = new StorageProperties();
        properties.getLocal().setPath(tempDirectory.toString());
        StorageMetadataStore metadataStore =
                org.mockito.Mockito.mock(StorageMetadataStore.class);
        org.mockito.Mockito.when(metadataStore.persistent()).thenReturn(true);
        org.mockito.Mockito.when(metadataStore.createObject(org.mockito.ArgumentMatchers.any()))
                .thenThrow(new IllegalStateException("database unavailable"));

        try (FileStorageManager manager = new FileStorageManager(properties, metadataStore)) {
            assertThrows(
                    IllegalStateException.class,
                    () ->
                            manager.upload(
                                    "tenant/1",
                                    "a.txt",
                                    "text/plain",
                                    1,
                                    new java.io.ByteArrayInputStream(
                                            "x".getBytes(
                                                    java.nio.charset.StandardCharsets.UTF_8))));
            // 登记抛异常（而非返回非正 id）也必须回删已落盘文件，不留孤儿
            assertTrue(manager.listAll().isEmpty());
        }
    }
}
