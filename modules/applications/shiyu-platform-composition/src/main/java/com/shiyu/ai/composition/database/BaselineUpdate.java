package com.shiyu.ai.composition.database;

/**
 * 一条数据库增补脚本在两种方言下的资源位置。
 *
 * <p>H2 与 PostgreSQL 的增补脚本内容按方言分开存放（H2 脚本散落在各 domain 模块的 resources 里，
 * PostgreSQL 脚本集中在 composition 模块的 {@code db/updates/postgresql/} 下），但“有哪些增补、按什么顺序执行”
 * 只有这一份清单。两种方言的初始化流程都遍历同一份注册表，不再各自维护一份列表。
 *
 * @param h2Resource H2 方言的脚本资源，例如 {@code classpath:db/updates/iam/20260914_platform_usage.sql}
 * @param postgresqlResource PostgreSQL 方言的脚本资源，例如 {@code
 *     classpath:db/updates/postgresql/iam/20260914_platform_usage.sql}
 * @param educationOnly 为 true 时只在 education 基线启用时执行
 */
record BaselineUpdate(String h2Resource, String postgresqlResource, boolean educationOnly) {

    /** 按方言取本次执行应使用的脚本资源。 */
    String resource(boolean postgresql) {
        return postgresql ? postgresqlResource : h2Resource;
    }
}
