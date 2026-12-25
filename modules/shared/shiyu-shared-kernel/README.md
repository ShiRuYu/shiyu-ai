# shiyu-shared-kernel

## 模块职责

共享内核：租户/用户/角色标识、租户作用域、执行上下文传播、领域事件与异常、分页请求。无内部依赖，是各域契约的共同底座。

## 依赖

- 内部模块：无
- 外部关键依赖：无（仅测试 JUnit）
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`TenantScope`、`ActorContext`、`DomainEvent`、`DomainException`（全仓异常树根）、`ControlFlowSignalException`、`PageRequest`、`ThreadContextPropagation`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
