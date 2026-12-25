# shiyu-common-event-spring

## 模块职责

默认事件实现：进程内直发；`shiyu.infrastructure.event.outbox-enabled=true` 时改走 JDBC outbox relay（认领租约+fencing、指数退避、死信终态、已发布行保留期清理）。含 JDBC 消费去重实现。引入 event-kafka 时本模块发布器退让。

## 依赖

- 内部模块：shiyu-common-event、shiyu-common-foundation、shiyu-shared-kernel
- 外部关键依赖：Spring JDBC
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`SpringEventAutoConfiguration`、`InProcessEventPublisher`、`JdbcOutboxEventPublisher`、`PostgresOutboxEventPublisher`、`JdbcEventConsumptionDeduplicator`

存量库注意：旧 `shiyu_event_inbox` 只有 event_id 主键，补列后旧主键仍挡第二个消费组登记同一事件，需人工重建为 (consumer, event_id) 主键。

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
