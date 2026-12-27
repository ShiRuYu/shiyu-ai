# shiyu-common-storage-redis

## 模块职责

Redis 存储实现：`shiyu.infrastructure.redis.provider=redis` 时装配
Lettuce 连接、`StringRedisTemplate` 与租约/幂等/限流的 Redis 实现，
供多实例部署共享短命状态；`provider=disabled`（默认）时不建连接，
由默认模块 `RedisFallbackConfiguration` 装配进程内本地实现。

## 依赖

- 内部模块：shiyu-common-storage
- 外部关键依赖：Spring Data Redis、Lettuce、Spring Context / Boot Autoconfigure
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`RedisInfrastructureConfiguration`、`RedisLeaseStore`、
`RedisIdempotencyStore`、`RedisRateLimitStore`

组件经 `AutoConfiguration.imports` 自动装配，不靠组合根扫描本包。
配置：`shiyu.infrastructure.redis.provider/url/password/key-prefix`，
URL 支持 userInfo 凭据、`rediss://` TLS 与 `?timeout=`。

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
