# shiyu-common-vector-jvector

## 模块职责

默认向量实现：JVector 本地 HNSW 图索引（按命名空间推导目录、旧目录原地认领）与 InMemory（按命名空间缓存）。配置 type=inmemory/jvector 时装配；type=pgvector 时退让给 pgvector 实现。组装层默认引入本模块。

## 依赖

- 内部模块：shiyu-common-vector、shiyu-common-foundation
- 外部关键依赖：JVector（仅本模块）
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`JVectorStoreAutoConfiguration`、`ConfiguredVectorStoreProvider`、`JVectorStore`、`InMemoryVectorStore`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
