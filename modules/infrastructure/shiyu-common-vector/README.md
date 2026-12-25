# shiyu-common-vector

## 模块职责

向量存储抽象：统一 VectorStore 接口，JVector 默认实现，可切换 pgvector/InMemory。

## 依赖

- 内部模块：shiyu-common-foundation、shiyu-shared-kernel
- 外部关键依赖：JVector、Spring JDBC、PostgreSQL
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`VectorStoreProvider`、`ConfiguredVectorStoreProvider`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
