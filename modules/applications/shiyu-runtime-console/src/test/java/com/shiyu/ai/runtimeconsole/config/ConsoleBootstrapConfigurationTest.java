package com.shiyu.ai.runtimeconsole.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 覆盖启动时持久化配置与命令行配置的合并规则。 */
class ConsoleBootstrapConfigurationTest {

    @TempDir Path appHome;

    @AfterEach
    void restoreProcessProperties() {
        System.clearProperty("app.home");
        System.clearProperty("shiyu.infrastructure.database.provider");
        System.clearProperty("mybatis-flex.datasource.agent.url");
        System.clearProperty("shiyu.ai.openai.api-key");
        System.clearProperty("spring.profiles.active");
        System.clearProperty("spring.profiles.include");
        ConsoleBootstrapConfiguration.resetForTests();
    }

    @Test
    void savedDatabaseProviderSelectsItsRealProfileWithoutDiscardingLauncherArguments() {
        System.setProperty("app.home", appHome.toString());
        ConfigSnapshotStore store = new ConfigSnapshotStore(appHome, new ObjectMapper(), SecretProtectorFactory.forPlatform(appHome));
        store.save(0,
                Map.of(
                        "shiyu.infrastructure.database.provider", "postgresql",
                        "mybatis-flex.datasource.agent.url", "jdbc:postgresql://127.0.0.1/shiyu"),
                Map.of(),
                Set.of());

        String[] prepared = ConsoleBootstrapConfiguration.loadPersistedValues(
                new String[] {"--spring.profiles.active=windows", "--server.port=9123"});

        assertTrue(java.util.Arrays.asList(prepared).contains("--spring.profiles.active=windows"));
        assertTrue(java.util.Arrays.asList(prepared).contains("--server.port=9123"));
        assertTrue(java.util.Arrays.asList(prepared).contains("--spring.profiles.include=postgresql"));
        assertEquals("postgresql", System.getProperty("shiyu.infrastructure.database.provider"));
        assertEquals("jdbc:postgresql://127.0.0.1/shiyu", System.getProperty("mybatis-flex.datasource.agent.url"));
    }

    @Test
    void savedSecretsAreNotWrittenToSystemProperties() {
        System.setProperty("app.home", appHome.toString());
        ConfigSnapshotStore store = new ConfigSnapshotStore(appHome, new ObjectMapper(), SecretProtectorFactory.forPlatform(appHome));
        store.save(0,
                Map.of("mybatis-flex.datasource.agent.url", "jdbc:postgresql://127.0.0.1/shiyu"),
                Map.of("shiyu.ai.openai.api-key", "sk-must-stay-out-of-system-properties"),
                Set.of());

        ConsoleBootstrapConfiguration.loadPersistedValues(new String[0]);

        assertEquals("jdbc:postgresql://127.0.0.1/shiyu", System.getProperty("mybatis-flex.datasource.agent.url"),
                "non-secret values still reach Spring through system properties");
        assertNull(System.getProperty("shiyu.ai.openai.api-key"),
                "decrypted secrets must never be written to JVM system properties");
        assertEquals("控制台配置", ConsoleBootstrapConfiguration.sourceOf("shiyu.ai.openai.api-key"));
    }

    @Test
    void explicitlySelectedDatabaseProfileOverridesTheSavedProvider() {
        System.setProperty("app.home", appHome.toString());
        ConfigSnapshotStore store = new ConfigSnapshotStore(appHome, new ObjectMapper(), SecretProtectorFactory.forPlatform(appHome));
        store.save(0, Map.of("shiyu.infrastructure.database.provider", "mysql"), Map.of(), Set.of());

        String[] prepared = ConsoleBootstrapConfiguration.loadPersistedValues(
                new String[] {"--spring.profiles.active=postgresql,external-infra"});

        assertEquals("postgresql", System.getProperty("shiyu.infrastructure.database.provider"));
        assertEquals("命令行", ConsoleBootstrapConfiguration.sourceOf("shiyu.infrastructure.database.provider"));
        assertFalse(java.util.Arrays.asList(prepared).contains("--spring.profiles.include=mysql"));
    }

    @Test
    void derivedDatabaseProfilePreservesOtherExplicitIncludedProfiles() {
        System.setProperty("app.home", appHome.toString());
        ConfigSnapshotStore store = new ConfigSnapshotStore(appHome, new ObjectMapper(), SecretProtectorFactory.forPlatform(appHome));
        store.save(0, Map.of("shiyu.infrastructure.database.provider", "mysql"), Map.of(), Set.of());

        String[] prepared = ConsoleBootstrapConfiguration.loadPersistedValues(new String[] {
                "--spring.profiles.active=windows",
                "--spring.profiles.include=observability"
        });

        assertTrue(java.util.Arrays.asList(prepared).contains("--spring.profiles.include=observability,mysql"));
    }
}
