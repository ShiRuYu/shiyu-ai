package com.shiyu.ai.runtimeconsole.config;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.file.Path;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.StandardEnvironment;

/**
 * 在 Spring 环境准备阶段把控制台快照里的持久化密钥挂为属性源。
 *
 * <p>与 {@link ConsoleBootstrapConfiguration#loadPersistedValues} 分工：启动引导只把非密钥配置
 * 写进系统属性，密钥留在这里按需解密。属性源挂在系统环境变量之后、应用配置之前，
 * 命令行、系统属性和环境变量仍优先于已保存的密钥；无密钥快照时什么都不做。</p>
 */
public final class ConsoleSecretsEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Path appHome = Path.of(System.getProperty("app.home", ".")).toAbsolutePath().normalize();
        ConfigSecretProtector protector = SecretProtectorFactory.forPlatform(appHome);
        ConfigSnapshotStore store = new ConfigSnapshotStore(appHome, new ObjectMapper(), protector);
        ConfigSnapshotStore.Snapshot current = store.current();
        if (current.encryptedSecrets().isEmpty()) {
            return;
        }
        ConsoleSecretsPropertySource source =
                new ConsoleSecretsPropertySource(current.encryptedSecrets(), protector);
        if (environment.getPropertySources().contains(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME)) {
            environment.getPropertySources()
                    .addAfter(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, source);
        } else {
            environment.getPropertySources().addLast(source);
        }
    }
}
