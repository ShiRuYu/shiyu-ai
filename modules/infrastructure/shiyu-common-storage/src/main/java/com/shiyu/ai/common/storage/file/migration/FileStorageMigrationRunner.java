package com.shiyu.ai.common.storage.file.migration;
import com.shiyu.ai.common.storage.file.adapter.LocalFileStorage;
import com.shiyu.ai.common.storage.file.service.FileStorageManager;

import com.shiyu.ai.common.storage.api.StorageMetadataStore;
import com.shiyu.ai.common.storage.api.StoredFile;
import com.shiyu.ai.common.storage.config.StorageMigrationProperties;
import com.shiyu.ai.common.storage.config.StorageProperties;
import com.shiyu.ai.common.storage.metadata.NoopStorageMetadataStore;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * 启动时存量文件迁移（shiyu.storage.migration.enabled 开启时）：把本地 sourcePath/namespace 下文件按原 key 复制到目标 s3/minio 后端，并把元数据 provider 改指新后端；不删源文件，可重复执行覆盖。
 */
@Component
@Slf4j
public class FileStorageMigrationRunner implements ApplicationRunner {

    /**
     * 迁移配置（开关、源路径、目标 provider、命名空间）。
     */
    private final StorageMigrationProperties migration;
    /**
     * 存储配置，复用其 providers 建目标后端。
     */
    private final StorageProperties storageProperties;
    /**
     * 元数据仓储，用于迁移后更新 provider；无实现时 Noop。
     */
    private final StorageMetadataStore metadataStore;

    /**
     * 注入迁移/存储配置与元数据仓储（可缺失）。
     *
     * @param migration 迁移配置
     * @param storageProperties 存储配置
     *
     * @param metadataStores 元数据仓储提供者
     */
    public FileStorageMigrationRunner(
            StorageMigrationProperties migration,
            StorageProperties storageProperties,
            ObjectProvider<StorageMetadataStore> metadataStores) {
        this.migration = migration;
        this.storageProperties = storageProperties;
        this.metadataStore = metadataStores.getIfAvailable(() -> NoopStorageMetadataStore.INSTANCE);
    }

    /**
     * 应用启动后执行：先校验配置，未启用直接返回；启用则逐个复制 namespace 下文件到目标后端（保留原 key），每复制一个就在对应租户上下文里更新元数据 provider，最后记 copied 日志。任一文件失败抛异常中断启动。
     *
     * @param args 启动参数，未使用
     */
    @Override
    public void run(ApplicationArguments args) throws Exception {
        migration.validate();
        if (!migration.isEnabled()) return;

        String destinationType = migration.getDestinationProvider().trim().toLowerCase(Locale.ROOT);
        StorageProperties destination = copyForDestination(destinationType);
        try (FileStorageManager target = new FileStorageManager(destination)) {
            LocalFileStorage source =
                    new LocalFileStorage(Path.of(migration.getSourcePath()), "local");
            List<StoredFile> objects = source.list(migration.getNamespace());
            int copied = 0;
            for (StoredFile object : objects) {
                try (var input = source.open(object.key()).inputStream()) {
                    target.uploadAtKey(
                            object.key(),
                            object.name(),
                            object.contentType(),
                            object.size(),
                            input);
                    updateMetadataProvider(object.key(), destinationType);
                    copied++;
                }
            }
            log.info(
                    "File storage migration completed: provider={}, namespace={}, copied={}",
                    destinationType,
                    migration.getNamespace(),
                    copied);
        }
    }

    private void updateMetadataProvider(String key, String provider) throws IOException {
        long tenantId = tenantId(key);
        com.shiyu.ai.kernel.context.TenantScope.withTenant(
                new com.shiyu.ai.kernel.context.TenantId(tenantId), () -> {
                    metadataStore.updateObjectProvider(tenantId, key, provider);
                    return null;
                });
    }

    private long tenantId(String key) throws IOException {
        if (key == null) throw new IOException("文件标识不能为空");
        for (String segment : key.split("/")) {
            try {
                return Long.parseLong(segment);
            } catch (NumberFormatException ignored) {
            }
        }
        throw new IOException("文件标识缺少租户标识: " + key);
    }

    private StorageProperties copyForDestination(String destinationType) {
        StorageProperties destination = new StorageProperties();
        destination.setType(destinationType);
        destination.setLocal(storageProperties.getLocal());
        destination.setProviders(storageProperties.getProviders());
        return destination;
    }
}
