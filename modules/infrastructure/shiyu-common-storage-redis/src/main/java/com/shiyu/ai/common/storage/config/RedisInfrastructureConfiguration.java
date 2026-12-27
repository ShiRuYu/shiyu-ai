package com.shiyu.ai.common.storage.config;

import com.shiyu.ai.common.storage.api.DistributedLeaseStore;
import com.shiyu.ai.common.storage.api.IdempotencyStore;
import com.shiyu.ai.common.storage.api.RateLimitStore;
import com.shiyu.ai.common.storage.idempotency.RedisIdempotencyStore;
import com.shiyu.ai.common.storage.lease.RedisLeaseStore;
import com.shiyu.ai.common.storage.rate.RedisRateLimitStore;

import io.lettuce.core.RedisURI;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.net.URI;

/**
 * Redis 基础设施自动装配：provider=redis 时创建 Lettuce 连接与租约/限流/幂等三个 Redis 实现；
 * disabled 时仅做配置校验、不建连接（本地回退见 {@link RedisFallbackConfiguration}）。
 *
 * <p>经 AutoConfiguration.imports 登记。组合根（PlatformCompositionAutoConfiguration）的
 * {@code @ComponentScan} 仍全包扫描 {@code com.shiyu.ai.common.storage} 且未带
 * AutoConfigurationExcludeFilter，故本类同时可被扫描与 imports 两路到达：Spring 的
 * ConfigurationClassParser 以配置类类名为键去重，同一配置类只解析一次、{@code @Bean}
 * 方法只注册一次（配置类本身可能以扫描名与全限定名两个 Bean 名各存一份，无状态、无影响；
 * common-web 的 XssFilterAutoConfiguration 已是同样的双路先例）。各 Bean 再加
 * {@link ConditionalOnMissingBean}，允许使用方以自有连接工厂/模板/store 覆盖默认装配。
 */
@AutoConfiguration
@EnableConfigurationProperties(RedisInfrastructureProperties.class)
public class RedisInfrastructureConfiguration {

    /**
     * 启动即校验 Redis 配置（provider 取值、redis 时 url 必填），校验不过阻止启动。
     *
     * @param properties Redis 配置
     * @return 校验标记 Bean（无状态）
     */
    @Bean
    @ConditionalOnMissingBean(RedisProviderValidator.class)
    public RedisProviderValidator redisProviderValidator(RedisInfrastructureProperties properties) {
        properties.validate();
        return new RedisProviderValidator();
    }

    /**
     * 按配置 URL 建 Lettuce 连接工厂：host/port（缺省 6379）/database 取自 URL；
     * userInfo 支持 {@code user:password}、{@code :password} 与仅 {@code password} 三种写法，
     * username 原样传入（Redis ACL 用户），密码优先取配置项（非空时）、否则取 URL；
     * {@code rediss://} 启用 TLS，URL 的 timeout/clientName/verifyPeer 等经
     * {@link LettuceClientConfiguration.LettuceClientConfigurationBuilder#apply(RedisURI)}
     * 一并生效。容器关闭时 destroy。
     *
     * @param properties Redis 配置
     * @return Lettuce 连接工厂
     */
    @Bean(destroyMethod = "destroy")
    @ConditionalOnRedisProvider
    @ConditionalOnMissingBean(RedisConnectionFactory.class)
    public LettuceConnectionFactory redisConnectionFactory(
            RedisInfrastructureProperties properties) {
        properties.validate();
        String url = properties.getUrl();
        RedisURI parsed = RedisURI.create(url);
        RedisStandaloneConfiguration configuration =
                new RedisStandaloneConfiguration(
                        parsed.getHost(), parsed.getPort() > 0 ? parsed.getPort() : 6379);
        configuration.setDatabase(Math.max(0, parsed.getDatabase()));

        // Lettuce 7 的 RedisURI 已无 getUsername/getPassword，凭据从 userInfo 自行拆：
        // 含冒号时冒号前为 username（可空）、其后整体为 password（可含冒号）；
        // 无冒号时整个 userInfo 按 Redis URI 约定视为 password。getUserInfo 已做百分号解码。
        String username = null;
        String urlPassword = null;
        String userInfo = URI.create(url).getUserInfo();
        if (userInfo != null && !userInfo.isEmpty()) {
            int separator = userInfo.indexOf(':');
            if (separator >= 0) {
                username = separator > 0 ? userInfo.substring(0, separator) : null;
                urlPassword = userInfo.substring(separator + 1);
            } else {
                urlPassword = userInfo;
            }
        }
        if (username != null && !username.isBlank()) {
            configuration.setUsername(username);
        }
        String password = properties.getPassword();
        if (password == null || password.isBlank()) {
            // 配置项为空（含 yml 默认空串）视为未配置，回退 URL 密码，
            // 避免空串把 URL 里的密码挡掉导致无密码连接。
            password = urlPassword;
        }
        if (password != null && !password.isBlank()) {
            configuration.setPassword(RedisPassword.of(password));
        }

        // apply 拷贝 ssl/startTls/verifyMode/timeout（非默认时）/clientName，不碰凭据；
        // 普通 redis:// 且无查询参数时与默认客户端配置等价。
        LettuceClientConfiguration clientConfiguration =
                LettuceClientConfiguration.builder().apply(parsed).build();
        return new LettuceConnectionFactory(configuration, clientConfiguration);
    }

    /**
     * 创建字符串 Redis 模板，供租约/限流/幂等实现共用。参数用接口类型，
     * 使用方自备任意 RedisConnectionFactory 时本模板仍可装配。
     *
     * @param connectionFactory Redis 连接工厂
     * @return StringRedisTemplate
     */
    @Bean
    @ConditionalOnRedisProvider
    @ConditionalOnMissingBean(StringRedisTemplate.class)
    public StringRedisTemplate stringRedisTemplate(RedisConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }

    /**
     * 注册 Redis 分布式租约存储。
     *
     * @param redis 字符串 Redis 模板
     * @param properties Redis 配置（key 前缀）
     * @return Redis 租约存储
     */
    @Bean
    @ConditionalOnRedisProvider
    @ConditionalOnMissingBean(DistributedLeaseStore.class)
    public DistributedLeaseStore redisLeaseStore(
            StringRedisTemplate redis, RedisInfrastructureProperties properties) {
        return new RedisLeaseStore(redis, properties);
    }

    /**
     * 注册 Redis 限流计数存储。
     *
     * @param redis 字符串 Redis 模板
     * @param properties Redis 配置（key 前缀）
     * @return Redis 限流存储
     */
    @Bean
    @ConditionalOnRedisProvider
    @ConditionalOnMissingBean(RateLimitStore.class)
    public RateLimitStore redisRateLimitStore(
            StringRedisTemplate redis, RedisInfrastructureProperties properties) {
        return new RedisRateLimitStore(redis, properties);
    }

    /**
     * 注册 Redis 幂等键存储。
     *
     * @param redis 字符串 Redis 模板
     * @param properties Redis 配置（key 前缀）
     * @return Redis 幂等存储
     */
    @Bean
    @ConditionalOnRedisProvider
    @ConditionalOnMissingBean(IdempotencyStore.class)
    public IdempotencyStore redisIdempotencyStore(
            StringRedisTemplate redis, RedisInfrastructureProperties properties) {
        return new RedisIdempotencyStore(redis, properties);
    }

    /**
     * 配置校验已执行的标记 Bean，无状态，仅为让校验随容器启动发生。
     */
    public record RedisProviderValidator() {}
}
