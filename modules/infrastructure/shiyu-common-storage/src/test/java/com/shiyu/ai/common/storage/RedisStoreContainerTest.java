package com.shiyu.ai.common.storage;

import static org.assertj.core.api.Assertions.assertThat;

import com.shiyu.ai.common.storage.config.RedisInfrastructureProperties;
import com.shiyu.ai.common.storage.idempotency.RedisIdempotencyStore;
import com.shiyu.ai.common.storage.lease.RedisLeaseStore;
import com.shiyu.ai.common.storage.rate.RedisRateLimitStore;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;

/**
 * Redis 容器测试：租约续期/释放、过期租约拒绝续租、限流超限不累计与幂等键行为。
 */
@Testcontainers(disabledWithoutDocker = true)
class RedisStoreContainerTest {

    @Container
    static final GenericContainer<?> REDIS =
            new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    private static LettuceConnectionFactory connectionFactory;
    private static StringRedisTemplate redis;

    @BeforeAll
    static void startRedis() {
        RedisStandaloneConfiguration configuration =
                new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379));
        connectionFactory = new LettuceConnectionFactory(configuration);
        connectionFactory.afterPropertiesSet();
        redis = new StringRedisTemplate(connectionFactory);
        redis.afterPropertiesSet();
    }

    @Test
    void supportsLeaseRenewReleaseAndIdempotency() {
        RedisInfrastructureProperties properties = new RedisInfrastructureProperties();
        properties.setKeyPrefix("container-test");
        RedisLeaseStore lease = new RedisLeaseStore(redis, properties);
        RedisIdempotencyStore idempotency = new RedisIdempotencyStore(redis, properties);

        assertThat(lease.tryAcquire("job", "owner-a", Duration.ofSeconds(10))).isTrue();
        assertThat(lease.tryAcquire("job", "owner-b", Duration.ofSeconds(10))).isFalse();
        assertThat(lease.renew("job", "owner-a", Duration.ofSeconds(10))).isTrue();
        lease.release("job", "owner-a");
        assertThat(lease.tryAcquire("job", "owner-b", Duration.ofSeconds(10))).isTrue();

        assertThat(idempotency.putIfAbsent("request-1", Duration.ofSeconds(10))).isTrue();
        assertThat(idempotency.putIfAbsent("request-1", Duration.ofSeconds(10))).isFalse();
        assertThat(idempotency.contains("request-1")).isTrue();
    }

    @Test
    void expiredLeaseCannotBeRenewedAndRateLimitRejectionDoesNotAccumulate() throws Exception {
        RedisInfrastructureProperties properties = new RedisInfrastructureProperties();
        properties.setKeyPrefix("container-test-2");
        RedisLeaseStore lease = new RedisLeaseStore(redis, properties);
        RedisRateLimitStore rateLimit = new RedisRateLimitStore(redis, properties);

        assertThat(lease.tryAcquire("job", "owner-a", Duration.ofMillis(100))).isTrue();
        Thread.sleep(300);
        assertThat(lease.renew("job", "owner-a", Duration.ofSeconds(10))).isFalse();
        assertThat(lease.tryAcquire("job", "owner-b", Duration.ofSeconds(10))).isTrue();

        Duration window = Duration.ofMinutes(1);
        assertThat(rateLimit.consume("tenant-1", 6, 10, window)).isTrue();
        assertThat(rateLimit.consume("tenant-1", 6, 10, window)).isFalse();
        // 被拒的 6 未累计，剩余 4 仍可放行。
        assertThat(rateLimit.consume("tenant-1", 4, 10, window)).isTrue();
        assertThat(rateLimit.consume("tenant-1", 1, 10, window)).isFalse();
    }
}
