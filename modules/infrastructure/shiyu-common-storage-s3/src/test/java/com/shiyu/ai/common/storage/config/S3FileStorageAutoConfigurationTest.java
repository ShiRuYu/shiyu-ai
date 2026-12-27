package com.shiyu.ai.common.storage.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.shiyu.ai.common.storage.file.port.KeyedFileStorage;
import com.shiyu.ai.common.storage.file.port.KeyedFileStorageFactory;
import com.shiyu.ai.common.storage.file.service.FileStorageManager;
import com.shiyu.ai.common.storage.metadata.NoopStorageMetadataStore;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 验证 S3 模块自动装配：imports 登记本模块配置；工厂 Bean 引入即注册
 * （供迁移按目标 type 建后端），KeyedFileStorage 后端仅在生效 type 为
 * S3 兼容类型时注册；四种 S3 兼容 provider 均可经工厂创建并注入管理器。
 */
@Tag("dev")
class S3FileStorageAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withUserConfiguration(S3FileStorageAutoConfiguration.class);

    @Test
    void autoConfigurationImportsRegisterS3FileStorageAutoConfiguration() throws Exception {
        String resource =
                "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";
        List<List<String>> registrations = new java.util.ArrayList<>();
        java.util.Enumeration<java.net.URL> resources =
                getClass().getClassLoader().getResources(resource);
        while (resources.hasMoreElements()) {
            try (InputStream stream = resources.nextElement().openStream()) {
                registrations.add(
                        new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                                .lines()
                                .map(String::trim)
                                .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                                .toList());
            }
        }
        assertThat(registrations)
                .contains(List.of(S3FileStorageAutoConfiguration.class.getName()));
    }

    @Test
    void registersFactoryButNoBackendForLocalType() {
        contextRunner
                .withPropertyValues("shiyu.storage.type=local")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(KeyedFileStorageFactory.class);
                            assertThat(context).doesNotHaveBean(KeyedFileStorage.class);
                        });
    }

    @Test
    void registersBackendForS3CompatibleType() {
        contextRunner
                .withPropertyValues(
                        "shiyu.storage.type=minio",
                        "shiyu.storage.providers.minio.endpoint=http://127.0.0.1:9001",
                        "shiyu.storage.providers.minio.bucket=test-bucket",
                        "shiyu.storage.providers.minio.access-key=test-access-key",
                        "shiyu.storage.providers.minio.secret-key=test-secret-key")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(KeyedFileStorageFactory.class);
                            assertThat(context).hasSingleBean(KeyedFileStorage.class);
                        });
    }

    @Test
    void shouldCreateAllSupportedS3CompatibleProviders() throws Exception {
        KeyedFileStorageFactory factory =
                new S3FileStorageAutoConfiguration().s3KeyedFileStorageFactory();
        for (String type : new String[] {"s3", "minio", "aliyun-oss", "tencent-cos"}) {
            StorageProperties properties = new StorageProperties();
            properties.setType(type);
            StorageProperties.S3Provider provider = new StorageProperties.S3Provider();
            provider.setEndpoint("http://127.0.0.1:9001");
            provider.setBucket("test-bucket");
            provider.setAccessKey("test-access-key");
            provider.setSecretKey("test-secret-key");
            properties.getProviders().put(type, provider);

            try (FileStorageManager manager =
                    new FileStorageManager(
                            properties,
                            NoopStorageMetadataStore.INSTANCE,
                            factory.create(type, provider))) {
                assertEquals(type, manager.type());
            }
        }
    }
}
