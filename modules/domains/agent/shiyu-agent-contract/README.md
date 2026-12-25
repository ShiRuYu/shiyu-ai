# shiyu-agent-contract

## 模块职责

Agent 域契约：运行时端口、上下文组装/检索端口、节点配置与执行历史服务接口。

## 依赖

- 内部模块：shiyu-shared-kernel
- 外部关键依赖：Lombok、SLF4J
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`AiRuntimePort`、`ContextAssemblyPort`、`ContextRetrievalPort`、`ExecutionHistoryService`、`NodeConfig`

## 相关文档

- [项目根 README](../../../../README.md)
- [项目文档 docs](../../../../docs/)
