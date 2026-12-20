package com.shiyu.ai.common.foundation.database;

import java.util.Collection;
import java.util.Set;

/**
 * 模块向数据库基线初始化贡献自有资源的扩展点：建表脚本、种子数据与预期表清单。
 *
 * <p>初始化器按 {@link #order()} 排序汇总各贡献者资源后统一执行/校验。
 */
public interface DatabaseBaselineContributor {

    /**
     * 贡献者执行顺序，数值小者先执行。
     *
     * @return 顺序值，默认 0
     */
    default int order() {
        return 0;
    }

    /**
     * 本模块建表（DDL）脚本的 classpath 资源路径。
     *
     * @return 资源路径集合，无则返回空集合
     */
    Collection<String> schemaResources();

    /**
     * 本模块种子数据脚本的 classpath 资源路径，在建表后执行。
     *
     * @return 资源路径集合，无则返回空集合
     */
    Collection<String> seedResources();

    /**
     * 本模块初始化后应存在的表名，供基线完整性校验。
     *
     * @return 预期表名集合
     */
    Set<String> expectedTables();
}
