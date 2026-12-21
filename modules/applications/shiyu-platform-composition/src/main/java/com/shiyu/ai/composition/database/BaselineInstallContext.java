package com.shiyu.ai.composition.database;

import lombok.extern.slf4j.Slf4j;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.List;
import java.util.function.Supplier;

/**
 * 各方言初始化流程共享的协作对象。
 *
 * <p>{@code schemaResources}/{@code seedResources} 以 Supplier 传入，是因为 {@link
 * DatabaseInitializer} 的这两个包级可见方法是留给测试重写（匿名子类）的扩展点，
 * 流程里必须走 Supplier 才能命中子类重写后的方法，而不是直接读目录。
 */
@Slf4j
record BaselineInstallContext(
        PathMatchingResourcePatternResolver resourceResolver,
        boolean educationEnabled,
        Supplier<List<String>> schemaResources,
        Supplier<List<String>> seedResources) {

    /** 依次幂等执行一组脚本资源；资源缺失或执行失败直接抛错，提示手动删除旧数据。 */
    void executeResources(Connection connection, List<String> locations, String phase)
            throws Exception {
        for (String location : locations) {
            Resource resource = resourceResolver.getResource(location);
            if (!resource.exists()) {
                throw new IllegalStateException(
                        "Missing database " + phase + " resource: " + location);
            }
            log.info("Executing database {} resource: {}", phase, location);
            String sql;
            try (var input = resource.getInputStream()) {
                sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            }
            try {
                IdempotentScriptExecutor.execute(connection, sql, location);
            } catch (Exception failure) {
                throw new IllegalStateException(
                        "Failed to execute database "
                                + phase
                                + " resource: "
                                + location
                                + "; existing data may be incompatible, delete the old"
                                + " database manually and restart",
                        failure);
            }
        }
    }

    /** 每次启动都执行的幂等增补脚本（未启用 education 时跳过 education 专属脚本）。 */
    List<String> updateResources(boolean postgresql) {
        return BaselineUpdateRegistry.updates(educationEnabled).stream()
                .map(update -> update.resource(postgresql))
                .toList();
    }
}
