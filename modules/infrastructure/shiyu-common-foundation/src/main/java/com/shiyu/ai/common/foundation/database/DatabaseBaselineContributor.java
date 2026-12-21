package com.shiyu.ai.common.foundation.database;

import java.util.Collection;

/**
 * 模块向数据初始化贡献自有资源的扩展点：建表脚本与种子数据。
 *
 * <p>初始化器按 {@link #order()} 排序汇总各贡献者资源后，每次启动幂等执行：
 * 建表脚本应带 {@code IF NOT EXISTS}，种子行已存在时跳过、不覆盖已有数据。
 * 不做数据版本检测，脚本与旧数据不兼容时由用户手动删除旧数据后重启。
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
     * 本模块建表（DDL）脚本的 classpath 资源路径，应使用 {@code IF NOT EXISTS} 保持幂等。
     *
     * @return 资源路径集合，无则返回空集合
     */
    Collection<String> schemaResources();

    /**
     * 本模块种子数据脚本的 classpath 资源路径，在建表后执行；已存在的种子行会被跳过。
     *
     * @return 资源路径集合，无则返回空集合
     */
    Collection<String> seedResources();
}
