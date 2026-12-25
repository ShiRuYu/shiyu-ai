# shiyu-memory-implementation

## 模块职责

MAGMA 记忆实现：四类关系图记忆、语义索引、上下文召回与治理。

## 依赖

- 内部模块：shiyu-memory-contract、shiyu-shared-kernel、shiyu-model-contract、shiyu-agent-contract、shiyu-common-foundation、shiyu-common-web、shiyu-common-mybatis、shiyu-common-vector
- 外部关键依赖：Caffeine、Sa-Token
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`MagmaMemoryService`、`MagmaContextRetrievalAdapter`、`MagmaConsolidationWorker`、`MemoryController`

## 相关文档

- [项目根 README](../../../../README.md)
- [项目文档 docs](../../../../docs/)
