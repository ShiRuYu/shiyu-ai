# Redis

版本：由 Spring Boot 4.2.1 BOM 管理（`spring-data-redis` + `lettuce-core`，无单独版本属性）

## 作用

Redis 是内存数据结构服务器：以键值方式提供字符串、哈希、列表、集合、有序集合等结构，单线程命令执行保证原子性，支持过期（TTL）、Lua 脚本、发布订阅与持久化（RDB/AOF）。典型用途是分布式缓存、限流计数、分布式锁/租约、幂等标记——即多实例部署时需要跨进程共享的短命状态。Lettuce 是其 Java 客户端（基于 Netty、连接可共享、支持异步/响应式 API），Spring Data Redis 在其上提供 `RedisTemplate`/`StringRedisTemplate` 模板抽象与序列化配置。

## 怎么使用

- 连接：`spring.data.redis.url=redis://host:6379/0`（或 host/port/password/database 分开配），Lettuce 自动装配连接工厂。
- 读写：`stringRedisTemplate.opsForValue().set(key, value, Duration.ofMinutes(5))`、`opsForHash()`、`opsForZSet()` 等按结构取操作器。
- 原子计数/限流：`INCR` + 首次设置 `EXPIRE`，或 Lua 脚本把「检查+递增」做成一次原子执行。
- 分布式锁/租约：`SET key token NX PX ttl` 抢占，释放时用 Lua 校验 token 再删除，避免误删他人锁。
- 边界：Redis 不是主数据库——数据可过期、可被淘汰，业务事实仍落关系库；键必须带业务前缀与租户维度防串扰。

## 项目中哪里引用

- 依赖：仅 `modules/infrastructure/shiyu-common-storage-redis/pom.xml` 引入 `spring-data-redis` 与 `lettuce-core`，默认 `shiyu-common-storage` 不再带 Redis 客户端；`shiyu-platform-composition` 已引入 redis 模块。
- 装配：redis 模块 `common/storage/config/RedisInfrastructureConfiguration.java`（provider=redis 时建连接与模板）；默认模块 `ConditionalOnRedisProvider.java` + `RedisProviderCondition.java`（按 `shiyu.infrastructure.redis.provider` 条件装配）、`RedisFallbackConfiguration.java`（provider=disabled 时装配本地实现兜底，未引入 redis 模块且 provider=disabled/未配置时同样生效）。
- 实现：redis 模块 `idempotency/RedisIdempotencyStore.java`（幂等标记）、`lease/RedisLeaseStore.java`（租约，本地版在默认模块 `LocalLeaseStore`）、`rate/RedisRateLimitStore.java`（限流计数，本地版在默认模块 `LocalRateLimitStore`）。
- 配置开关：`application.yml` 中 `shiyu.infrastructure.redis.provider` 默认 `disabled`（环境变量 `SHIYU_INFRA_REDIS_PROVIDER`），`SHIYU_REDIS_URL` 默认 `redis://127.0.0.1:6379/0`，另有 `SHIYU_REDIS_PASSWORD`、`SHIYU_REDIS_KEY_PREFIX`（默认 `shiyu`）。

## 起到的功能

1. **可选的分布式状态层**：默认关闭，单机部署用本地内存实现（租约/限流/幂等）零依赖启动；多实例部署时切 `SHIYU_INFRA_REDIS_PROVIDER=redis`，同一套接口换成 Redis 实现，业务代码不变。
2. **幂等防重**：请求幂等键写入 Redis 并设 TTL，重复提交（重试、双击、网关重发）在多实例下也能被识别拦截。
3. **租约互斥**：后台任务/索引重建等需要「同一时刻只有一个实例执行」的工作用租约抢占，带过期自动释放，实例宕机不死锁。
4. **分布式限流**：限流计数跨实例共享，避免单机限流在集群下被放大 N 倍。
5. **键隔离**：统一 key-prefix（默认 `shiyu`）与租户维度拼键，同一 Redis 可多应用/多租户共用不串扰。
