package com.shiyu.ai.common.storage.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/**
 * 验证存储模块自动装配登记与 Redis URL 解析：imports 登记的类都存在；
 * URL 的 username/password、rediss TLS 与 timeout 正确落到连接工厂
 * （工厂只构造不初始化、不连 Redis）。
 */
@Tag("dev")
class StorageConfigurationTest {

    @Test
    void autoConfigurationImportsListExistingConfigurationClasses() throws Exception {
        String resource = "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertThat(stream).isNotNull();
            List<String> classNames =
                    new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                            .lines()
                            .map(String::trim)
                            .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                            .toList();
            assertThat(classNames)
                    .containsExactly(
                            FileStorageConfiguration.class.getName(),
                            RedisInfrastructureConfiguration.class.getName(),
                            RedisFallbackConfiguration.class.getName());
            for (String className : classNames) {
                assertThat(Class.forName(className)).isNotNull();
            }
        }
    }

    @Test
    void parsesUsernamePasswordTlsAndTimeoutFromRedissUrl() {
        RedisInfrastructureProperties properties = redisProperties(
                "rediss://alice:secret@redis.example.com:6380/2?timeout=5s", null);

        LettuceConnectionFactory factory =
                new RedisInfrastructureConfiguration().redisConnectionFactory(properties);

        assertThat(factory.getStandaloneConfiguration().getHostName())
                .isEqualTo("redis.example.com");
        assertThat(factory.getStandaloneConfiguration().getPort()).isEqualTo(6380);
        assertThat(factory.getStandaloneConfiguration().getDatabase()).isEqualTo(2);
        assertThat(factory.getStandaloneConfiguration().getUsername()).isEqualTo("alice");
        assertThat(factory.getPassword()).isEqualTo("secret");
        assertThat(factory.getClientConfiguration().isUseSsl()).isTrue();
        assertThat(factory.getClientConfiguration().getCommandTimeout())
                .isEqualTo(Duration.ofSeconds(5));
    }

    @Test
    void emptyConfiguredPasswordFallsBackToUrlPassword() {
        // yml 中 password 默认空串，不能把 URL 里的密码挡掉；:pass 写法无 username。
        RedisInfrastructureProperties properties =
                redisProperties("redis://:onlypass@127.0.0.1:6379/0", "");

        LettuceConnectionFactory factory =
                new RedisInfrastructureConfiguration().redisConnectionFactory(properties);

        assertThat(factory.getStandaloneConfiguration().getUsername()).isNull();
        assertThat(factory.getPassword()).isEqualTo("onlypass");
        assertThat(factory.getClientConfiguration().isUseSsl()).isFalse();
    }

    @Test
    void configuredPasswordWinsOverUrlPasswordAndPortDefaults() {
        RedisInfrastructureProperties properties =
                redisProperties("redis://bob:urlpass@127.0.0.1/1", "configpass");

        LettuceConnectionFactory factory =
                new RedisInfrastructureConfiguration().redisConnectionFactory(properties);

        assertThat(factory.getStandaloneConfiguration().getPort()).isEqualTo(6379);
        assertThat(factory.getStandaloneConfiguration().getDatabase()).isEqualTo(1);
        assertThat(factory.getStandaloneConfiguration().getUsername()).isEqualTo("bob");
        assertThat(factory.getPassword()).isEqualTo("configpass");
    }

    private RedisInfrastructureProperties redisProperties(String url, String password) {
        RedisInfrastructureProperties properties = new RedisInfrastructureProperties();
        properties.setProvider("redis");
        properties.setUrl(url);
        properties.setPassword(password);
        return properties;
    }
}
