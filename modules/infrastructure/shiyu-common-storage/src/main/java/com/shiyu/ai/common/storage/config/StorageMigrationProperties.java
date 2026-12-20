package com.shiyu.ai.common.storage.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Getter;
import lombok.Setter;

/**
 * 存量文件迁移配置（shiyu.storage.migration）：开启后启动时把 sourcePath 下文件迁到目标 S3/MinIO 后端。
 */
@ConfigurationProperties(prefix = "shiyu.storage.migration")
@Getter
@Setter
public class StorageMigrationProperties {

    /**
     * 是否启用启动迁移，默认关闭。
     */
    private boolean enabled;
    /**
     * 待迁移的本地源目录；启用时必填。
     */
    private String sourcePath;
    /**
     * 目标后端，只允许 s3 或 minio；启用时必填。
     */
    private String destinationProvider;
    /**
     * 迁入的命名空间；启用时必填。
     */
    private String namespace;

    /**
     * 启用时校验 sourcePath/namespace 非空且目标为 s3/minio，否则抛 IllegalStateException；未启用直接通过。
     */
    public void validate() {
        if (!enabled) return;
        if (sourcePath == null || sourcePath.isBlank()) {
            throw new IllegalStateException("启用文件迁移时必须配置 shiyu.storage.migration.source-path");
        }
        if (destinationProvider == null
                || destinationProvider.isBlank()
                || !("s3".equalsIgnoreCase(destinationProvider)
                        || "minio".equalsIgnoreCase(destinationProvider))) {
            throw new IllegalStateException("文件迁移目标必须是 s3 或 minio");
        }
        if (namespace == null || namespace.isBlank()) {
            throw new IllegalStateException("启用文件迁移时必须配置 shiyu.storage.migration.namespace");
        }
    }
}
