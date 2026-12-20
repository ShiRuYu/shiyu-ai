package com.shiyu.ai.common.storage.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import lombok.Getter;
import lombok.Setter;

/**
 * 文件基础设施配置（shiyu.infrastructure.file）：provider 为新配置项，未配置时回退到旧的 shiyu.storage.type。
 */
@ConfigurationProperties(prefix = "shiyu.infrastructure.file")
@Getter
@Setter
public class FileInfrastructureProperties {

    /**
     * 文件后端 provider，如 local/s3/minio；为空表示沿用旧配置。
     */
    private String provider;

    /**
     * 解析实际生效的 provider：新配置非空优先（去空白），否则用旧配置值。
     *
     * @param legacyType 旧配置 shiyu.storage.type 的值
     *
     * @return 生效的 provider 名
     */
    public String resolveProvider(String legacyType) {
        return provider == null || provider.isBlank() ? legacyType : provider.trim();
    }
}
