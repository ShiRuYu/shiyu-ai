# shiyu-common-event-kafka

## 模块职责

Kafka 事件实现：事件随业务事务落 outbox 表，relay 投递到 Kafka 主题（失败退避、耗尽进死信主题）。引入本模块即生效并优先于 spring 实现；`@EnableKafka` 内聚在此，spring-kafka 只在本模块直接引入。

## 依赖

- 内部模块：shiyu-common-event-spring（复用 JDBC outbox 基类与去重实现）
- 外部关键依赖：Spring Kafka
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`KafkaEventAutoConfiguration`、`KafkaOutboxEventPublisher`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
