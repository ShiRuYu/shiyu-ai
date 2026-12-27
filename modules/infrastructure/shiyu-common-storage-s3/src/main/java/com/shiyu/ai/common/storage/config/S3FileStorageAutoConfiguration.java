package com.shiyu.ai.common.storage.config;

import com.shiyu.ai.common.storage.file.adapter.S3CompatibleFileStorageFactory;
import com.shiyu.ai.common.storage.file.port.KeyedFileStorage;
import com.shiyu.ai.common.storage.file.port.KeyedFileStorageFactory;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.env.Environment;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

import java.util.Locale;
import java.util.Set;

/**
 * S3 兼容文件后端自动装配：仅当引入本模块且配置 type/provider 为
 * s3/minio/aliyun-oss/tencent-cos 时注册 {@link KeyedFileStorage}，
 * 由默认 storage 模块的 FileStorageManager 注入使用。
 * 未引入本模块而配置为 S3 类型时，FileStorageManager 明确报错提示引入。
 */
@AutoConfiguration
@ConditionalOnClass(name = "software.amazon.awssdk.services.s3.S3Client")
@EnableConfigurationProperties({StorageProperties.class, FileInfrastructureProperties.class})
public class S3FileStorageAutoConfiguration {

    /**
     * 外部后端工厂：不随生效 type 条件装配，引入本模块即注册，
     * 供存量迁移等需按任意目标 type 现场建后端的场景取用。
     *
     * @return S3 兼容后端工厂
     */
    @Bean
    @ConditionalOnMissingBean(KeyedFileStorageFactory.class)
    public KeyedFileStorageFactory s3KeyedFileStorageFactory() {
        return S3CompatibleFileStorageFactory::create;
    }

    /**
     * 按生效 type 对应的 provider 配置创建 S3 兼容后端。
     *
     * @param properties 存储配置
     * @param infrastructureProperties 文件基础设施配置，提供新 provider
     * @return S3 兼容文件后端
     */
    @Bean
    @ConditionalOnMissingBean(KeyedFileStorage.class)
    @Conditional(S3TypeCondition.class)
    public KeyedFileStorage s3KeyedFileStorage(
            StorageProperties properties, FileInfrastructureProperties infrastructureProperties) {
        String type = infrastructureProperties
                .resolveProvider(properties.getType())
                .trim()
                .toLowerCase(Locale.ROOT);
        StorageProperties.S3Provider provider = properties.getProviders().get(type);
        if (provider == null) {
            throw new IllegalStateException("未配置文件存储提供商: shiyu.storage.providers." + type);
        }
        return S3CompatibleFileStorageFactory.create(type, provider);
    }

    /** 生效 type 为 S3 兼容类型时成立（新 provider 配置优先于旧 type）。 */
    static class S3TypeCondition implements Condition {

        private static final Set<String> S3_TYPES =
                Set.of("s3", "minio", "aliyun-oss", "tencent-cos");

        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            Environment environment = context.getEnvironment();
            String provider =
                    environment.getProperty("shiyu.infrastructure.file.provider", "");
            String type = provider == null || provider.isBlank()
                    ? environment.getProperty("shiyu.storage.type", "local")
                    : provider;
            return S3_TYPES.contains(type.trim().toLowerCase(Locale.ROOT));
        }
    }
}
