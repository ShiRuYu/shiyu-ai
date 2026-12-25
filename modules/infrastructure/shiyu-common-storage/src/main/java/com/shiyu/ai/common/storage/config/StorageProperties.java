package com.shiyu.ai.common.storage.config;

import com.shiyu.ai.common.storage.api.*;
import com.shiyu.ai.common.storage.backup.*;
import com.shiyu.ai.common.storage.lease.*;
import com.shiyu.ai.common.storage.metadata.*;
import com.shiyu.ai.common.storage.rate.*;
import com.shiyu.ai.common.storage.security.*;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 文件存储配置（shiyu.storage）：type 选默认后端，local 为本地根目录，providers 为按名注册的 S3 兼容后端（s3/minio 等）。
 */
@Data
@ConfigurationProperties(prefix = "shiyu.storage")
public class StorageProperties {

    /**
     * 默认存储后端类型，如 local/s3/minio。
     */
    private String type = "local";

    private Local local = new Local();

    private Map<String, S3Provider> providers = new LinkedHashMap<>();

    private Cleanup cleanup = new Cleanup();

    /**
     * 本地磁盘后端配置。
     */
    @Data
    public static class Local {
        /**
         * 本地存储根目录，文件按 namespace/key 落在其下；默认 ${app.home}/data/uploads。
         * 注意 Binder 只解析配置源中值的占位符，字段默认值里的 ${app.home} 不会被解析，
         * 故在 {@link #getPath()} 中手工替换，避免无 yml 配置时落到字面量目录。
         */
        private String path = "${app.home}/data/uploads";

        /**
         * 本地存储根目录，${app.home} 占位符按系统属性 app.home 解析（缺失时为当前目录），
         * 与 EmbeddedBackupService 的口径一致；已解析的配置值不含占位符、原样返回。
         *
         * @return 解析后的本地存储根目录，可为 null（显式配空时由调用方校验）
         */
        public String getPath() {
            if (path == null) {
                return null;
            }
            return path.replace("${app.home}", System.getProperty("app.home", "."));
        }
    }

    /**
     * 定时清理配置（shiyu.storage.cleanup）：清理失败/过期续传会话、孤儿分片、
     * 过期临时文件与无元数据引用的对象文件。只删超过保留期且确认无引用的内容。
     */
    @Data
    public static class Cleanup {
        /** 是否启用定时清理，默认开启。 */
        private boolean enabled = true;
        /**
         * 保留期，默认 7 天：会话过期/终态、临时文件与无引用对象文件超过保留期才删。
         * 配为 0 或负数视为配置错误，清理服务跳过执行（宁可不删，不可误删）。
         * 调度间隔另由 shiyu.storage.cleanup.interval-ms 控制（默认 1 小时）。
         */
        private Duration retention = Duration.ofDays(7);
    }

    /**
     * 单个 S3 兼容后端配置，providers 的键即 provider 名。
     */
    @Data
    public static class S3Provider {
        private String endpoint;
        /**
         * S3 region，默认 us-east-1（MinIO 等通常忽略但签名需要）。
         */
        private String region = "us-east-1";
        /**
         * 目标 bucket 名。
         */
        private String bucket;
        /**
         * 访问密钥 id。
         */
        private String accessKey;
        /**
         * 访问密钥 secret。
         */
        private String secretKey;
        /**
         * 是否用 path-style 寻址（endpoint/bucket/key），MinIO 等自建服务通常需开启。
         */
        private boolean pathStyleAccess;
        /**
         * 对外访问的公开基础 URL，用于拼直链；为空则不生成公开链接。
         */
        private String publicBaseUrl;
    }
}
