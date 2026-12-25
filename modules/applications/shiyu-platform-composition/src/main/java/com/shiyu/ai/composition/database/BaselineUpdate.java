package com.shiyu.ai.composition.database;

/**
 * 一条数据库增补脚本的资源位置。
 *
 * <p>仓库只保留 H2 一份脚本（散落在各 domain 模块的 resources 里）；PostgreSQL 启动时由
 * {@link H2ToPostgresqlConverter} 把同一份脚本运行时转换为 PostgreSQL 方言后执行，
 * 不再维护第二份方言文件。“有哪些增补、按什么顺序执行”只有注册表这一份清单。
 *
 * @param resource H2 源脚本资源，例如 {@code classpath:db/updates/iam/20260914_platform_usage.sql}
 * @param educationOnly 为 true 时只在 education 基线启用时执行
 */
record BaselineUpdate(String resource, boolean educationOnly) {}
