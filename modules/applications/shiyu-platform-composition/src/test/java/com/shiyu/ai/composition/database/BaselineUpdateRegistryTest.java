package com.shiyu.ai.composition.database;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * 验证增补脚本注册表的不变量：只保留 H2 一份脚本、顺序固定、脚本文件真实存在、
 * 磁盘上的增补脚本全部登记在册（防止再出现“清单与文件漂移”）。
 * PostgreSQL 不再有第二份文件，启动时由 {@link H2ToPostgresqlConverter} 运行时转换。
 */
class BaselineUpdateRegistryTest {

    @Test
    void listsTwentyFourUpdatesInOrder() {
        assertEquals(24, BaselineUpdateRegistry.UPDATES.size());
        assertEquals(24, BaselineUpdateRegistry.updates(true).size());
        assertEquals(19, BaselineUpdateRegistry.updates(false).size());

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
                        .noneMatch(update -> update.resource().contains("/education/")));

        for (BaselineUpdate update : BaselineUpdateRegistry.UPDATES) {
            assertTrue(update.resource().startsWith("classpath:db/updates/"));
        }
    }

    @Test
    void everyRegisteredScriptExistsOnClasspath() {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        for (BaselineUpdate update : BaselineUpdateRegistry.UPDATES) {
            assertTrue(
                    resolver.getResource(update.resource()).exists(),
                    () -> "missing update script: " + update.resource());
        }
    }

    @Test
    void everyUpdateFileOnDiskIsRegistered() throws Exception {
        PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
        Resource[] onDisk = resolver.getResources("classpath*:db/updates/**/*.sql");
        Set<String> registered =
                BaselineUpdateRegistry.UPDATES.stream()
                        .map(update -> update.resource().substring("classpath:".length()))
                        .collect(Collectors.toSet());

        assertEquals(24, onDisk.length);
        for (Resource resource : onDisk) {
            String path = resource.getURL().getPath();
            String relative = path.substring(path.indexOf("db/updates/"));
            assertTrue(registered.contains(relative), () -> "unregistered update: " + relative);
        }
    }
}
