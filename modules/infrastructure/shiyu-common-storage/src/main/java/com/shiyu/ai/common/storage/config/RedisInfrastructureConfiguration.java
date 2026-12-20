package com.shiyu.ai.common.storage.config;

import com.shiyu.ai.common.storage.api.DistributedLeaseStore;
import com.shiyu.ai.common.storage.api.IdempotencyStore;
import com.shiyu.ai.common.storage.api.RateLimitStore;
import com.shiyu.ai.common.storage.idempotency.RedisIdempotencyStore;
import com.shiyu.ai.common.storage.lease.RedisLeaseStore;
import com.shiyu.ai.common.storage.rate.RedisRateLimitStore;

import io.lettuce.core.RedisURI;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.net.URI;

/**
 * Redis 基础设施装配：provider=redis 时创建 Lettuce 连接与租约/限流/幂等三个 Redis 实现；disabled 时仅做配置校验、不建连接。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RedisInfrastructureProperties.class)
public class RedisInfrastructureConfiguration {

    /**
     * 启动即校验 Redis 配置（provider 取值、redis 时 url 必填），校验不过阻止启动。
     *
     * @param properties Redis 配置
     * @return 校验标记 Bean（无状态）
     */
    @Bean
    public RedisProviderValidator redisProviderValidator(RedisInfrastructureProperties properties) {
        properties.validate();
        return new RedisProviderValidator();
   }

    /**
     * 按配置 URL 建 Lettuce 连接工厂：解析 host/port（缺省 6379）与 database，密码优先取配置项、其次取 URL userInfo；容器关闭时 destroy。
     *
     * @param properties Redis 配置
     * @return Lettuce 连接工厂
     */
    @Bean(destroyMethod = "destroy")
    @ConditionalOnRedisProvider
   public LettuceConnectionFactory redisConnectionFactory(
           RedisInfrastructureProperties properties) {
        properties.validate();
        URI uri = URI.create(properties.getUrl());
        RedisURI parsed = RedisURI.create(properties.getUrl());
        RedisStandaloneConfiguration configuration =
                new RedisStandaloneConfiguration(
                        uri.getHost(), uri.getPort() > 0 ? uri.getPort() : 6379);
        configuration.setDatabase(Math.max(0, parsed.getDatabase()));
        String password = properties.getPassword();
        if (password == null && uri.getUserInfo() != null && uri.getUserInfo().contains(":")) {
            password = uri.getUserInfo().substring(uri.getUserInfo().indexOf(':') + 1);
        }
        if (password != null && !password.isBlank()) {
            configuration.setPassword(RedisPassword.of(password));
        }
        return new LettuceConnectionFactory(configuration);
   }

    /**
     * 创建字符串 Redis 模板，供租约/限流/幂等实现共用。
     *
     * @param connectionFactory Lettuce 连接工厂
     * @return StringRedisTemplate
     */
   @Bean
    @ConditionalOnRedisProvider
    public StringRedisTemplate stringRedisTemplate(LettuceConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }

    /**
     * 注册 Redis 分布式租约存储。
     *
     * @param redis 字符串 Redis 模板
     * @param properties Redis 配置（key 前缀）
     *
     * @return Redis 租约存储
     */
    @Bean
    @ConditionalOnRedisProvider
   public DistributedLeaseStore redisLeaseStore(
           StringRedisTemplate redis, RedisInfrastructureProperties properties) {
        return new RedisLeaseStore(redis, properties);
   }

    /**
     * 注册 Redis 限流计数存储。
     *
     * @param redis 字符串 Redis 模板
     * @param properties Redis 配置（key 前缀）
     *
     * @return Redis 限流存储
     */
    @Bean
    @ConditionalOnRedisProvider
   public RateLimitStore redisRateLimitStore(
           StringRedisTemplate redis, RedisInfrastructureProperties properties) {
        return new RedisRateLimitStore(redis, properties);
   }

    /**
     * 注册 Redis 幂等键存储。
     *
     * @param redis 字符串 Redis 模板
     * @param properties Redis 配置（key 前缀）
     *
     * @return Redis 幂等存储
     */
    @Bean
    @ConditionalOnRedisProvider
   public IdempotencyStore redisIdempotencyStore(
           StringRedisTemplate redis, RedisInfrastructureProperties properties) {
        return new RedisIdempotencyStore(redis, properties);
    }

    /**
     * 配置校验已执行的标记 Bean，无状态，仅为让校验随容器启动发生。
     */
    public record RedisProviderValidator() {}
}
