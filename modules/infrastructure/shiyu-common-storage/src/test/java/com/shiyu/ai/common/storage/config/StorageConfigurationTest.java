package com.shiyu.ai.common.storage.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 验证默认 storage 模块自动装配登记：imports 只登记本模块的
 * FileStorageConfiguration 与 RedisFallbackConfiguration 且类都存在；
 * Redis 实现的登记与 URL 解析在 shiyu-common-storage-redis 模块测试。
 */
@Tag("dev")
class StorageConfigurationTest {

    @Test
    void autoConfigurationImportsListExistingConfigurationClasses() throws Exception {
        String resource = "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(stream).isNotNull();
            List<String> classNames =
                    new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                            .lines()
                            .map(String::trim)
                            .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                            .toList();
            assertThat(classNames)
                    .containsExactly(
                            FileStorageConfiguration.class.getName(),
                            RedisFallbackConfiguration.class.getName());
            for (String className : classNames) {
                assertThat(Class.forName(className)).isNotNull();
            }
        }
    }
}
