# Caffeine

版本：3.3.1（根 `pom.xml` 的 `caffeine.version`）

## 作用

高性能 Java 本地缓存库（Guava Cache 的继任者）：基于 Window TinyLFU 淘汰策略，命中率与吞吐优于 LRU。核心概念：`Cache<K,V>`（手动 get/put）、`LoadingCache`（未命中自动加载）、`Caffeine.newBuilder()` 配置 maximumSize、expireAfterWrite/Access、refreshAfterWrite、weakKeys/softValues、removalListener、stats 统计。

## 怎么使用

- 建缓存：`Caffeine.newBuilder().maximumSize(1000).expireAfterWrite(Duration.ofMinutes(30)).build()`。
- 读：`cache.get(key, k -> load(k))` 原子加载防击穿；`getIfPresent` 只查不加载。
- 写/失效：`put`、`invalidate(key)`、`invalidateAll()`；写路径主动失效保证一致性。
- 边界：本地缓存只在本进程有效，多实例需靠 TTL/失效广播或改 Redis；缓存对象应不可变或拷贝返回。

## 项目中哪里引用

- agent 域：`cache/AgentCacheManager.java`（Agent 定义缓存）、`runtime/port/AgentRuntimeStateStore.java`（暂停执行内存保留，默认 30 分钟/上限 1000）、`runtime/model/AgentExecutionContext.java`。
- iam 域：`infrastructure/auth/SaTokenDaoImpl.java`（Token/Session 热缓存）、`service/impl/MenuServiceImpl.java`、`DictServiceImpl.java`（菜单/字典缓存）。
- knowledge 域：`infrastructure/graph/MemoryGraphStore.java`、`infrastructure/index/adapter/EmbeddedIndexStorage.java`（索引句柄缓存、空闲关闭）。
- model 域：`infrastructure/adapter/AbstractModelAdapter.java`（模型客户端缓存）。
- conversation 域：`web/support/imports/CharacterImportPreviewStore.java`（导入预览暂存）。

## 起到的功能

1. **暂停热恢复**：暂停的 Agent 执行在 TTL 内保留内存实例，恢复免查库重建；过期只丢副本，DB 检查点仍可恢复。
2. **鉴权与菜单加速**：Token/Session、菜单树、字典走本地缓存，减少每请求查库；写操作主动失效。
3. **索引与图句柄复用**：Lucene 索引、记忆图按空间缓存打开句柄，空闲自动关闭释放文件锁。
4. **模型客户端复用**：平台 ChatModel 实例缓存，避免每次调用重建 HTTP 客户端。
