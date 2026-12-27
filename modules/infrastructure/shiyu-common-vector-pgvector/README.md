# shiyu-common-vector-pgvector

## 模块职责

pgvector 向量实现：PostgreSQL vector 扩展存取、命名空间隔离、打开时初始化表结构。引入本模块且配置 type=pgvector 时装配，装配优先于 jvector 实现；启动期校验数据源为 PostgreSQL。

## 依赖

- 内部模块：shiyu-common-vector、shiyu-common-foundation
- 外部关键依赖：Spring JDBC（PostgreSQL 驱动由组装层提供）
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`PgVectorStoreAutoConfiguration`、`PgVectorStoreProvider`、`PgVectorStore`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
