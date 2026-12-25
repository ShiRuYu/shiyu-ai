package com.shiyu.ai.composition.database;

import lombok.extern.slf4j.Slf4j;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * 各方言初始化流程共享的协作对象。
 *
 * <p>{@code schemaResources}/{@code seedResources} 以 Supplier 传入，是因为 {@link
 * DatabaseInitializer} 的这两个包级可见方法是留给测试重写（匿名子类）的扩展点，
 * 流程里必须走 Supplier 才能命中子类重写后的方法，而不是直接读目录。
 *
 * <p>仓库只保留 H2 一份脚本：H2 流程原样执行，PostgreSQL 流程经 {@link H2ToPostgresqlConverter}
 * 运行时转换后执行同一批资源。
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
        executeConvertedResources(connection, locations, phase, Function.identity());
    }

    /** 依次幂等执行一组经方言转换的脚本资源（PostgreSQL 运行时转换 H2 源脚本）。 */
    void executeConvertedResources(
            Connection connection,
            List<String> locations,
            String phase,
            Function<String, String> converter)
            throws Exception {
        for (String location : locations) {
            log.info("Executing database {} resource: {}", phase, location);
            executeSql(connection, converter.apply(readResource(location, phase)), location, phase);
        }
    }

    /** 幂等执行一段已组装好的脚本（如转换后的建表全集、identity 序列推进）。 */
    void executeSql(Connection connection, String sql, String location, String phase)
            throws Exception {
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

    /** 按顺序读取一组脚本资源原文；资源缺失直接抛错。 */
    List<String> readResources(List<String> locations, String phase) throws Exception {
        List<String> sources = new ArrayList<>(locations.size());
        for (String location : locations) {
            sources.add(readResource(location, phase));
        }
        return sources;
    }

    /** 每次启动都执行的幂等增补脚本（未启用 education 时跳过 education 专属脚本）。 */
    List<String> updateResources() {
        return BaselineUpdateRegistry.updates(educationEnabled).stream()
                .map(BaselineUpdate::resource)
                .toList();
    }

    private String readResource(String location, String phase) throws Exception {
        Resource resource = resourceResolver.getResource(location);
        if (!resource.exists()) {
            throw new IllegalStateException(
                    "Missing database " + phase + " resource: " + location);
        }
        try (var input = resource.getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
