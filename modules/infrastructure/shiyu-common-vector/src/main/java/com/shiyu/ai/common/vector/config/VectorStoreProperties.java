package com.shiyu.ai.common.vector.config;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * legacy 向量存储配置 {@code shiyu.vector-store.*}：后端类型、向量维度与 JVector 数据目录，
 * 同时作为 provider 打开各命名空间时的默认值来源。类型最终生效值由
 * {@link VectorInfrastructureProperties#resolveProvider(String)} 决定，本类的 {@code type} 只是兜底。
 */
@Data
@ConfigurationProperties(prefix = "shiyu.vector-store")
public class VectorStoreProperties {

    /** 向量存储类型: inmemory, jvector, pgvector（可被 shiyu.infrastructure.vector.provider 覆盖） */
    private String type = "inmemory";

    /** 向量维度 */
    private int dimension = 512;

    /** JVector 持久化目录 */
    private String dataDir = "${app.home}/data/vector";

    /**
     * 返回展开 {@code ${app.home}} 占位符后的数据目录。
     *
     * @return {@code dataDir} 中的 {@code ${app.home}} 已替换为系统属性 {@code app.home}
     *         （未设置时为当前目录 {@code .}）；无占位符或 {@code dataDir} 为 null 时原样返回。
     */
    public String getResolvedDataDir() {
        String dir = dataDir;
        if (dir != null && dir.contains("${app.home}")) {
            String appHome = System.getProperty("app.home", ".");
            dir = dir.replace("${app.home}", appHome);
        }
        return dir;
    }
}
