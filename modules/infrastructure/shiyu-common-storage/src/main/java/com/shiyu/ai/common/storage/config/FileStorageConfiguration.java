package com.shiyu.ai.common.storage.config;

import com.shiyu.ai.common.storage.api.BackupManifestContributor;
import com.shiyu.ai.common.storage.api.ContentSecurityScanner;
import com.shiyu.ai.common.storage.api.ObjectStorage;
import com.shiyu.ai.common.storage.api.StorageMetadataStore;
import com.shiyu.ai.common.storage.backup.EmbeddedBackupService;
import com.shiyu.ai.common.storage.file.adapter.FileStorageObjectStorage;
import com.shiyu.ai.common.storage.file.migration.FileStorageMigrationRunner;
import com.shiyu.ai.common.storage.file.port.KeyedFileStorage;
import com.shiyu.ai.common.storage.file.port.KeyedFileStorageFactory;
import com.shiyu.ai.common.storage.file.port.ResumableUploadHandler;
import com.shiyu.ai.common.storage.file.service.FileStorageManager;
import com.shiyu.ai.common.storage.file.service.ResumableUploadService;
import com.shiyu.ai.common.storage.file.service.StorageCleanupService;
import com.shiyu.ai.common.storage.metadata.JdbcStorageMetadataStore;
import com.shiyu.ai.common.storage.metadata.NoopStorageMetadataStore;
import com.shiyu.ai.common.storage.security.EmbeddedContentSecurityScanner;
import com.shiyu.ai.common.storage.web.FileController;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;

/**
 * 文件存储自动装配：绑定 shiyu.storage 等配置，显式注册本模块全部组件
 * （元数据仓储、内容扫描、文件管理器、对象存储适配、断点续传、存量迁移、
 * 嵌入式备份、文件接口、定时清理），不再靠组合根组件扫描本包。
 * 经 AutoConfiguration.imports 登记；组合根仍全包扫描本模块时同一配置类只解析一次
 * （见 shiyu-common-storage-redis 的 RedisInfrastructureConfiguration 说明），各 Bean 的
 * {@link ConditionalOnMissingBean} 允许使用方以自有实现覆盖。
 *
 * <p>依赖外部 Bean 的组件一律经 {@link ObjectProvider} 在实例化时取用，
 * 不用 {@code @ConditionalOnBean} 做解析期判定：组合根扫描可能先于
 * Boot 的 JdbcTemplate 自动配置解析本类，解析期条件会误判缺失。
 * 无 JdbcTemplate 时元数据仓储退化为 Noop（不落库），备份服务保留但明确不可用；
 * 无业务 ResumableUploadHandler 时续传服务保留但上传操作明确报错、清理照常。
 */
@AutoConfiguration
@EnableConfigurationProperties({
    StorageProperties.class,
    FileInfrastructureProperties.class,
    StorageMigrationProperties.class
})
public class FileStorageConfiguration {

    /**
     * 元数据仓储：有 JdbcTemplate 时用 JDBC 落库实现，否则 Noop 不落库。
     *
     * @param jdbcTemplates JDBC 模板提供者，可缺失
     * @return 元数据仓储
     */
    @Bean
    @ConditionalOnMissingBean(StorageMetadataStore.class)
    public StorageMetadataStore storageMetadataStore(
            ObjectProvider<JdbcTemplate> jdbcTemplates) {
        JdbcTemplate jdbcTemplate = jdbcTemplates.getIfAvailable();
        return jdbcTemplate == null
                ? NoopStorageMetadataStore.INSTANCE
                : new JdbcStorageMetadataStore(jdbcTemplate);
    }

    /**
     * 内嵌内容安全扫描器（扩展名白名单/魔数/大小）。
     *
     * @return 内容安全扫描器
     */
    @Bean
    @ConditionalOnMissingBean(ContentSecurityScanner.class)
    public ContentSecurityScanner contentSecurityScanner() {
        return new EmbeddedContentSecurityScanner();
    }

    /**
     * 创建文件存储管理器：先以新配置 provider 覆盖旧 type，再注入元数据仓储（无实现时用 Noop）。
     * 容器中已有外部后端 Bean（shiyu-common-storage-s3 按 S3 兼容 type 装配）时
     * 走注入构造器；没有则走仅 local 的旧构造器，非 local type 明确报错提示引入 s3 模块。
     * 容器关闭时调用其 close 释放后端资源。
     *
     * @param properties 存储配置（后端类型、本地路径、S3 providers）
     * @param infrastructureProperties 文件基础设施配置，提供新 provider
     * @param metadataStores 元数据仓储提供者，可缺失
     * @param keyedFileStorages 外部文件后端提供者，可缺失（未引入 s3 模块或 type=local）
     * @return 文件存储管理器
     * @throws IOException 初始化本地目录等失败时抛出
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(FileStorageManager.class)
    public FileStorageManager fileStorageManager(
            StorageProperties properties,
            FileInfrastructureProperties infrastructureProperties,
            ObjectProvider<StorageMetadataStore> metadataStores,
            ObjectProvider<KeyedFileStorage> keyedFileStorages)
            throws IOException {
        properties.setType(infrastructureProperties.resolveProvider(properties.getType()));
        KeyedFileStorage keyedFileStorage = keyedFileStorages.getIfAvailable();
        return keyedFileStorage == null
                ? new FileStorageManager(properties, pickMetadataStore(metadataStores))
                : new FileStorageManager(
                        properties, pickMetadataStore(metadataStores), keyedFileStorage);
    }

    /**
     * ObjectStorage 适配器：把对象存储契约转发给 FileStorageManager。
     *
     * @param storageManager 文件存储管理器
     * @return 对象存储
     */
    @Bean
    @ConditionalOnMissingBean(ObjectStorage.class)
    public ObjectStorage objectStorage(FileStorageManager storageManager) {
        return new FileStorageObjectStorage(storageManager);
    }

    /**
     * 断点续传服务。业务 handler 经 ObjectProvider 取用：无业务模块接入时为 null，
     * 上传操作明确报错，过期会话清理仍可由定时清理驱动。
     *
     * @param properties 存储配置
     * @param objectStorage 合并后文件写入的对象存储
     * @param securityScanner 合并后整文件安全扫描
     * @param uploadHandlers 业务接入提供者，可缺失
     * @param metadataStores 会话/分片元数据仓储提供者，可缺失
     * @return 断点续传服务
     */
    @Bean
    @ConditionalOnMissingBean(ResumableUploadService.class)
    public ResumableUploadService resumableUploadService(
            StorageProperties properties,
            ObjectStorage objectStorage,
            ContentSecurityScanner securityScanner,
            ObjectProvider<ResumableUploadHandler> uploadHandlers,
            ObjectProvider<StorageMetadataStore> metadataStores) {
        return new ResumableUploadService(
                properties,
                objectStorage,
                securityScanner,
                uploadHandlers.getIfAvailable(),
                pickMetadataStore(metadataStores));
    }

    /**
     * 启动时存量文件迁移（shiyu.storage.migration.enabled 开启时执行，未开启直接返回）。
     *
     * @param migration 迁移配置
     * @param properties 存储配置
     * @param metadataStores 元数据仓储提供者，可缺失
     * @param keyedFileStorageFactories 外部后端工厂提供者，可缺失（未引入 s3 模块时迁移启用会明确报错）
     * @return 迁移运行器
     */
    @Bean
    @ConditionalOnMissingBean(FileStorageMigrationRunner.class)
    public FileStorageMigrationRunner fileStorageMigrationRunner(
            StorageMigrationProperties migration,
            StorageProperties properties,
            ObjectProvider<StorageMetadataStore> metadataStores,
            ObjectProvider<KeyedFileStorageFactory> keyedFileStorageFactories) {
        return new FileStorageMigrationRunner(
                migration, properties, metadataStores, keyedFileStorageFactories);
    }

    /**
     * 嵌入式备份服务（仅 H2 部署可用，非 H2 定时跳过、手动明确报错）。
     * 无 JdbcTemplate 时仍注册（调用方注入不失败），备份操作明确报不可用。
     *
     * @param jdbcTemplates JDBC 模板提供者，可缺失
     * @param dataDir 数据目录
     * @param backupDir 备份目录
     * @param enabled 是否启用
     * @param hourlyRetention 小时备份保留份数
     * @param dailyRetention 日备份保留份数
     * @param maxTotalBytes 备份总容量上限（字节）
     * @param manifestContributors 备份清单贡献者提供者
     * @return 嵌入式备份服务
     */
    @Bean
    @ConditionalOnMissingBean(EmbeddedBackupService.class)
    public EmbeddedBackupService embeddedBackupService(
            ObjectProvider<JdbcTemplate> jdbcTemplates,
            @Value("${shiyu.storage.data-dir:${app.home}/data}") String dataDir,
            @Value("${shiyu.storage.backup.directory:${app.home}/data/backups}") String backupDir,
            @Value("${shiyu.storage.backup.enabled:true}") boolean enabled,
            @Value("${shiyu.storage.backup.hourly-retention:24}") int hourlyRetention,
            @Value("${shiyu.storage.backup.daily-retention:30}") int dailyRetention,
            @Value("${shiyu.storage.backup.max-total-bytes:21474836480}") long maxTotalBytes,
            ObjectProvider<BackupManifestContributor> manifestContributors) {
        return new EmbeddedBackupService(
                jdbcTemplates.getIfAvailable(),
                dataDir,
                backupDir,
                enabled,
                hourlyRetention,
                dailyRetention,
                maxTotalBytes,
                manifestContributors);
    }

    /**
     * 文件管理接口（/api/iam/files）；shiyu.storage.web.enabled=false 时不注册。
     *
     * @param storageManager 文件存储管理器
     * @param securityScanner 内容安全扫描器
     * @return 文件控制器
     */
    @Bean
    @ConditionalOnMissingBean(FileController.class)
    @ConditionalOnProperty(
            prefix = "shiyu.storage.web",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true)
    public FileController fileController(
            FileStorageManager storageManager, ContentSecurityScanner securityScanner) {
        return new FileController(storageManager, securityScanner);
    }

    /**
     * 存储定时清理（失败/过期会话、孤儿分片、过期临时文件、无引用对象）；
     * shiyu.storage.cleanup.enabled=false 时不注册。
     *
     * @param properties 存储配置（含 cleanup 保留期）
     * @param storageManagers 文件存储管理器提供者
     * @param resumableUploadServices 断点续传服务提供者
     * @param metadataStores 元数据仓储提供者
     * @return 定时清理服务
     */
    @Bean
    @ConditionalOnMissingBean(StorageCleanupService.class)
    @ConditionalOnProperty(
            prefix = "shiyu.storage.cleanup",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true)
    public StorageCleanupService storageCleanupService(
            StorageProperties properties,
            ObjectProvider<FileStorageManager> storageManagers,
            ObjectProvider<ResumableUploadService> resumableUploadServices,
            ObjectProvider<StorageMetadataStore> metadataStores) {
        return new StorageCleanupService(
                properties, storageManagers, resumableUploadServices, metadataStores);
    }

    /**
     * 挑元数据仓储：优先落库实现，其次任一实现，都没有用 Noop。
     * 避免多个候选时 ObjectProvider.getIfAvailable 抛 NoUniqueBeanDefinitionException。
     */
    private StorageMetadataStore pickMetadataStore(
            ObjectProvider<StorageMetadataStore> metadataStores) {
        return metadataStores
                .stream()
                .filter(StorageMetadataStore::persistent)
                .findFirst()
                .orElseGet(
                        () ->
                                metadataStores
                                        .stream()
                                        .findFirst()
                                        .orElse(NoopStorageMetadataStore.INSTANCE));
    }
}
