# shiyu-common-event

## 模块职责

领域事件契约：发布接口、事件模型、outbox 与消费去重契约、事件配置。不含实现、不引 spring-jdbc/spring-kafka；投递方式由引入的实现模块决定。

## 依赖

- 内部模块：shiyu-shared-kernel
- 外部关键依赖：Spring Boot 自动配置（仅配置属性注解）
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`DomainEventPublisher`、`OutboxRelayedEvent`、`EventConsumptionDeduplicator`、`EventInfrastructureProperties`

实现：`shiyu-common-event-spring`（默认）、`shiyu-common-event-kafka`（引入后优先）。

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
