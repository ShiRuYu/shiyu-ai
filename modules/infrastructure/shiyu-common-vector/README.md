# shiyu-common-vector

## 模块职责

向量存储契约：VectorStore/VectorStoreProvider SPI、模型与配置属性，不含实现、不引 jvector/spring-jdbc；后端由引入的实现模块决定，配置 type 与已引入实现不匹配时启动报错指明该引入的模块。

## 依赖

- 内部模块：shiyu-common-foundation、shiyu-shared-kernel
- 外部关键依赖：Spring Boot 自动配置（仅配置属性注解）
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`VectorStore`、`VectorStoreProvider`、`VectorStoreProperties`、`VectorInfrastructureProperties`、`VectorProviderResolver`

实现：`shiyu-common-vector-jvector`（默认，inmemory/jvector）、`shiyu-common-vector-pgvector`（pgvector，引入后优先）。

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
