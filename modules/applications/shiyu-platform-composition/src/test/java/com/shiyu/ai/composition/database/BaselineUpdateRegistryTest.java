package com.shiyu.ai.composition.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 验证增补脚本注册表的不变量：H2 与 PostgreSQL 共用同一份清单、顺序一致、脚本文件真实存在、
 * 磁盘上的 PostgreSQL 增补脚本全部登记在册（防止再出现“清单与文件漂移”）。
 */
class BaselineUpdateRegistryTest {

    @Test
    void listsTwentyThreeUpdatesInOrderWithBothDialects() {
        assertEquals(23, BaselineUpdateRegistry.UPDATES.size());
        assertEquals(
                23,
                BaselineUpdateRegistry.updates(true).size());
        assertEquals(
                18,
                BaselineUpdateRegistry.updates(false).size());

        // education 专属脚本只有 5 个，且只在 education 启用时执行。
        assertEquals(
                5,
                BaselineUpdateRegistry.UPDATES.stream()
                        .filter(BaselineUpdate::educationOnly)
                        .count());
        assertTrue(
                BaselineUpdateRegistry.updates(false).stream()
                        .noneMatch(BaselineUpdate::educationOnly));
        assertTrue(
                BaselineUpdateRegistry.updates(false).stream()
                        .noneMatch(update -> update.h2Resource().contains("/education/")));

        for (BaselineUpdate update : BaselineUpdateRegistry.UPDATES) {
            assertTrue(update.h2Resource().startsWith("classpath:db/updates/"));
            assertTrue(update.postgresqlResource().startsWith("classpath:db/updates/postgresql/"));
        }
    }

    @Test
    void everyRegisteredScriptExistsOnClasspath() {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        for (BaselineUpdate update : BaselineUpdateRegistry.UPDATES) {
            assertTrue(
                    resolver.getResource(update.h2Resource()).exists(),
                    () -> "missing H2 update script: " + update.h2Resource());
            assertTrue(
                    resolver.getResource(update.postgresqlResource()).exists(),
                    () -> "missing PostgreSQL update script: " + update.postgresqlResource());
        }
    }

    @Test
    void everyPostgresqlUpdateFileOnDiskIsRegistered() throws Exception {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        Resource[] onDisk =
                resolver.getResources("classpath*:db/updates/postgresql/**/*.sql");
        Set<String> registered =
                BaselineUpdateRegistry.UPDATES.stream()
                        .map(update -> update.postgresqlResource().substring("classpath:".length()))
                        .collect(Collectors.toSet());

        assertEquals(23, onDisk.length);
        for (Resource resource : onDisk) {
            String path = resource.getURL().getPath();
            String relative = path.substring(path.indexOf("db/updates/postgresql/"));
            assertTrue(registered.contains(relative), () -> "unregistered update: " + relative);
        }
        // H2 与 PostgreSQL 的脚本一一对应（同名同日期），不允许一方多一方少。
        Set<String> h2Names =
                BaselineUpdateRegistry.UPDATES.stream()
                        .map(
                                update ->
                                        update.h2Resource()
                                                .substring(
                                                        update.h2Resource().lastIndexOf('/') + 1))
                        .collect(Collectors.toSet());
        Set<String> pgNames =
                Arrays.stream(onDisk)
                        .map(resource -> resource.getFilename())
                        .collect(Collectors.toSet());
        assertEquals(h2Names, pgNames);
    }
}
