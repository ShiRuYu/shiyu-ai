package com.shiyu.ai.runtimeconsole.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;

/** 覆盖控制台密钥后处理器：密钥进 Spring 环境、不进系统属性、外部值优先。 */
class ConsoleSecretsEnvironmentPostProcessorTest {

    @TempDir Path appHome;

    @AfterEach
    void restoreProcessProperties() {
        System.clearProperty("app.home");
        System.clearProperty("shiyu.ai.openai.api-key");
        System.clearProperty("shiyu.infrastructure.redis.password");
    }

    @Test
    void exposesSavedSecretsWithoutTouchingSystemProperties() {
        System.setProperty("app.home", appHome.toString());
        ConfigSnapshotStore store = new ConfigSnapshotStore(
                appHome, new ObjectMapper(), SecretProtectorFactory.forPlatform(appHome));
        store.save(0, Map.of(), Map.of("shiyu.ai.openai.api-key", "sk-test-secret"), Set.of());

        StandardEnvironment environment = new StandardEnvironment();
        new ConsoleSecretsEnvironmentPostProcessor()
                .postProcessEnvironment(environment, new SpringApplication(EmptyConfig.class));

        assertTrue(environment.getPropertySources().contains(ConsoleSecretsPropertySource.NAME));
        assertEquals("sk-test-secret", environment.getProperty("shiyu.ai.openai.api-key"));
        assertNull(System.getProperty("shiyu.ai.openai.api-key"),
                "decrypted secrets must never be written to JVM system properties");
    }

    @Test
    void externalValuesStillWinOverSavedSecrets() {
        System.setProperty("app.home", appHome.toString());
        ConfigSnapshotStore store = new ConfigSnapshotStore(
                appHome, new ObjectMapper(), SecretProtectorFactory.forPlatform(appHome));
        store.save(0, Map.of(),
                Map.of("shiyu.infrastructure.redis.password", "saved-password"), Set.of());
        System.setProperty("shiyu.infrastructure.redis.password", "env-override");

        StandardEnvironment environment = new StandardEnvironment();
        new ConsoleSecretsEnvironmentPostProcessor()
                .postProcessEnvironment(environment, new SpringApplication(EmptyConfig.class));

        assertEquals("env-override", environment.getProperty("shiyu.infrastructure.redis.password"));
    }

    @Test
    void doesNothingWhenNoSecretsAreSaved() {
        System.setProperty("app.home", appHome.toString());
        StandardEnvironment environment = new StandardEnvironment();
        new ConsoleSecretsEnvironmentPostProcessor()
                .postProcessEnvironment(environment, new SpringApplication(EmptyConfig.class));

        assertTrue(!environment.getPropertySources().contains(ConsoleSecretsPropertySource.NAME));
    }

    @Test
    void springBootPicksUpThePostProcessorFromFactoriesRegistration() {
        System.setProperty("app.home", appHome.toString());
        ConfigSnapshotStore store = new ConfigSnapshotStore(
                appHome, new ObjectMapper(), SecretProtectorFactory.forPlatform(appHome));
        store.save(0, Map.of(), Map.of("shiyu.ai.openai.api-key", "sk-boot-secret"), Set.of());

        SpringApplication application = new SpringApplication(EmptyConfig.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setBannerMode(Banner.Mode.OFF);
        application.setLogStartupInfo(false);
        try (ConfigurableApplicationContext context = application.run()) {
            assertEquals("sk-boot-secret", context.getEnvironment().getProperty("shiyu.ai.openai.api-key"));
            assertTrue(context.getEnvironment().getPropertySources().contains(ConsoleSecretsPropertySource.NAME));
            assertNull(System.getProperty("shiyu.ai.openai.api-key"));
        }
    }

    /** 最小空配置，仅用于验证启动时的环境后处理器注册。 */
    @Configuration
    static class EmptyConfig {}
}
