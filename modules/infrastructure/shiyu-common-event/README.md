# shiyu-common-event

## 模块职责

事件基础设施：领域事件发布、Outbox（JDBC/PostgreSQL/Kafka）与消费去重。

## 依赖

- 内部模块：shiyu-common-foundation、shiyu-shared-kernel
- 外部关键依赖：Spring JDBC、Kafka
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`DomainEventPublisher`、`InProcessEventPublisher`、`JdbcOutboxEventPublisher`、`KafkaOutboxEventPublisher`、`EventConsumptionDeduplicator`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
