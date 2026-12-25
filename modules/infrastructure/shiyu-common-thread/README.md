# shiyu-common-thread

## 模块职责

线程基础设施：线程池配置与上下文（租户/用户/追踪）传播。

## 依赖

- 内部模块：shiyu-common-foundation、shiyu-shared-kernel
- 外部关键依赖：Micrometer、OpenTelemetry
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`ThreadPoolConfig`、`SafeExecutorService`、`ContextPropagatingScheduledExecutorService`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
