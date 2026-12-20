package com.shiyu.ai.common.storage.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * 验证文件基础设施配置：provider 为空时保留旧 storageType、显式 provider 覆盖旧值。
 */
class FileInfrastructurePropertiesTest {

    @Test
    void blankProviderKeepsLegacyStorageType() {
        FileInfrastructureProperties properties = new FileInfrastructureProperties();

        assertThat(properties.resolveProvider("s3")).isEqualTo("s3");
    }

    @Test
    void configuredProviderOverridesLegacyStorageType() {
        FileInfrastructureProperties properties = new FileInfrastructureProperties();
        properties.setProvider("minio");

        assertThat(properties.resolveProvider("local")).isEqualTo("minio");
    }
}
