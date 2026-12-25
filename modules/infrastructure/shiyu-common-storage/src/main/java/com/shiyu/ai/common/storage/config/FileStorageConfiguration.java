package com.shiyu.ai.common.storage.config;
import com.shiyu.ai.common.storage.file.service.FileStorageManager;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.io.IOException;

/**
 * 文件存储自动装配：绑定 shiyu.storage 等配置，创建 FileStorageManager 单例，容器关闭时调用其 close 释放后端资源。
 * 经 AutoConfiguration.imports 登记；组合根仍全包扫描本模块时同一配置类只解析一次（见 RedisInfrastructureConfiguration 说明），
 * Bean 上的 {@link ConditionalOnMissingBean} 允许使用方以自有 FileStorageManager 覆盖。
 */
@AutoConfiguration
@EnableConfigurationProperties({
    StorageProperties.class,
    FileInfrastructureProperties.class,
    StorageMigrationProperties.class
})
public class FileStorageConfiguration {

    /**
     * 创建文件存储管理器：先以新配置 provider 覆盖旧 type，再注入元数据仓储（无实现时用 Noop）。
     *
     * @param properties 存储配置（后端类型、本地路径、S3 providers）
     *
     * @param infrastructureProperties 文件基础设施配置，提供新 provider
     * @param metadataStores 元数据仓储提供者，可缺失
     *
     * @return 文件存储管理器
     * @throws IOException 初始化本地目录等失败时抛出
     */
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(FileStorageManager.class)
    public FileStorageManager fileStorageManager(
            StorageProperties properties,
            FileInfrastructureProperties infrastructureProperties,
            ObjectProvider<StorageMetadataStore> metadataStores)
            throws IOException {
        properties.setType(infrastructureProperties.resolveProvider(properties.getType()));
        return new FileStorageManager(
                properties, metadataStores.getIfAvailable(() -> NoopStorageMetadataStore.INSTANCE));
    }
}
