package com.shiyu.ai.common.storage.file.migration;
import com.shiyu.ai.common.storage.file.adapter.LocalFileStorage;
import com.shiyu.ai.common.storage.file.port.KeyedFileStorage;
import com.shiyu.ai.common.storage.file.port.KeyedFileStorageFactory;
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

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * 启动时存量文件迁移（shiyu.storage.migration.enabled 开启时）：把本地 sourcePath/namespace 下文件按原 key 复制到目标 s3/minio 后端，并把元数据 provider 改指新后端；不删源文件，可重复执行覆盖。目标后端经注入的 {@link KeyedFileStorageFactory} 现场创建（由 shiyu-common-storage-s3 模块提供，与当前生效 type 无关）；未引入该模块而开启迁移时明确报错。
 */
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
     * 外部后端工厂提供者；未引入 shiyu-common-storage-s3 时为空。
     */
    private final ObjectProvider<KeyedFileStorageFactory> keyedFileStorageFactories;

    /**
     * 注入迁移/存储配置与元数据仓储（可缺失）。
     *
     * @param migration 迁移配置
     * @param storageProperties 存储配置
     * @param metadataStores 元数据仓储提供者
     * @param keyedFileStorageFactories 外部后端工厂提供者，可缺失
     */
    public FileStorageMigrationRunner(
            StorageMigrationProperties migration,
            StorageProperties storageProperties,
            ObjectProvider<StorageMetadataStore> metadataStores,
            ObjectProvider<KeyedFileStorageFactory> keyedFileStorageFactories) {
        this.migration = migration;
        this.storageProperties = storageProperties;
        this.metadataStore = metadataStores.getIfAvailable(() -> NoopStorageMetadataStore.INSTANCE);
        this.keyedFileStorageFactories = keyedFileStorageFactories;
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
        try (FileStorageManager target =
                new FileStorageManager(
                        destination,
                        NoopStorageMetadataStore.INSTANCE,
                        createDestinationStorage(destinationType, destination))) {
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

    /**
     * 经注入工厂建目标后端：无工厂（未引入 s3 模块）或目标 provider 未配置时
     * 抛 IllegalStateException 阻止启动，不静默跳过迁移。
     */
    private KeyedFileStorage createDestinationStorage(
            String destinationType, StorageProperties destination) {
        KeyedFileStorageFactory factory = keyedFileStorageFactories.getIfAvailable();
        if (factory == null) {
            throw new IllegalStateException(
                    "文件迁移目标 '"
                            + destinationType
                            + "' 需要引入 shiyu-common-storage-s3 模块（S3 兼容实现），"
                            + "或关闭 shiyu.storage.migration.enabled");
        }
        StorageProperties.S3Provider provider = destination.getProviders().get(destinationType);
        if (provider == null) {
            throw new IllegalStateException(
                    "未配置文件存储提供商: shiyu.storage.providers." + destinationType);
        }
        return factory.create(destinationType, provider);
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
