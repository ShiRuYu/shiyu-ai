package com.shiyu.ai.common.storage.config;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * 验证存储迁移配置：禁用时无需运维参数、启用时要求本地源与 S3 兼容目标。
 */
class StorageMigrationPropertiesTest {

    @Test
    void disabledMigrationNeedsNoOperationalSettings() {
        new StorageMigrationProperties().validate();
    }

    @Test
    void enabledMigrationRequiresLocalSourceAndS3CompatibleTarget() {
        StorageMigrationProperties properties = new StorageMigrationProperties();
        properties.setEnabled(true);
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class);

        properties.setSourcePath("/data/files");
        properties.setDestinationProvider("s3");
        assertThatThrownBy(properties::validate).isInstanceOf(IllegalStateException.class);

        properties.setNamespace("tenant/1");
        properties.validate();
    }
}
