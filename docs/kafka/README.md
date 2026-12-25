# Kafka

版本：由 Spring Boot 4.2.1 BOM 管理（`spring-kafka`，无单独版本属性）；测试用 Testcontainers Kafka。

## 作用

Apache Kafka 是分布式事件流平台：生产者把消息追加写入主题（Topic）的分区日志，消费者按消费组（Consumer Group）独立位点（offset）拉取，消息保留期内可重放。核心特性：高吞吐、分区内有序、至少一次投递语义、生产者幂等与事务、死信主题处理毒消息。适合跨服务事件分发、用量/审计等异步流水、削峰填谷。Spring Kafka 在其上提供 `KafkaTemplate` 发送模板与 `@KafkaListener` 声明式消费、容器工厂与错误处理。

## 怎么使用

- 生产：`kafkaTemplate.send(topic, key, value)`，key 决定分区（同 key 有序）；可靠性配 `acks=all` + `enable.idempotence=true`。
- 消费：`@KafkaListener(topics="...", groupId="...")` 方法接收消息；手动/自动提交 offset 决定重投行为。
- 至少一次语义下消费者必须幂等：以事件 ID 落库去重后再处理业务。
- 失败处理：重试退避 + 死信主题（DLQ）隔离反复失败的消息，避免阻塞分区。
- 事务发件箱（Outbox）：业务事务内先写 outbox 表，relay 进程再转发到 Kafka，解决「落库与发消息」双写不一致。

## 项目中哪里引用

- 依赖：`modules/infrastructure/shiyu-common-event/pom.xml` 与 `modules/domains/governance/shiyu-governance-implementation/pom.xml` 引入 `spring-kafka`。
- 事件装配：`common/event/config/EventInfrastructureConfiguration.java` 按 `shiyu.infrastructure.event.provider` 三选一（`in-process` 默认 / `postgres-outbox` / `kafka`）；provider=kafka 时建 producer 工厂（字符串序列化、acks=all、幂等开启）、`KafkaTemplate` 与消费去重器。
- 发布：`common/event/outbox/KafkaOutboxEventPublisher.java`——事件先随业务事务写 outbox，relay 按间隔批量转发信封 JSON 到主题，失败重试、超限进死信主题。
- 消费：governance 域 `usage/config/UsageKafkaConsumerConfiguration.java`（`@ConditionalOnProperty` provider=kafka 才装配）、`usage/event/UsageMeasurementKafkaConsumer.java`、`UsageMeasurementEventListener.java`、`UsageMeasurementOutboxRelayListener.java`；composition 层 `integration/governance/UsageEventListener.java`。
- 配置开关：`application.yml` 中 `shiyu.infrastructure.event.provider` 默认 `in-process`（`SHIYU_INFRA_EVENT_PROVIDER`）；Kafka 参数 `SHIYU_KAFKA_TOPIC`（默认 `shiyu.domain-events.v1`）、`SHIYU_KAFKA_BOOTSTRAP_SERVERS`（默认 `127.0.0.1:9092`）、`SHIYU_KAFKA_DEAD_LETTER_TOPIC`、`SHIYU_KAFKA_RELAY_INTERVAL_MS`（5000）、`SHIYU_KAFKA_RELAY_BATCH_SIZE`（100）、`SHIYU_KAFKA_MAX_ATTEMPTS`（5）。

## 起到的功能

1. **可选的跨进程事件总线**：默认进程内事件零依赖；多实例/跨服务部署切 `SHIYU_INFRA_EVENT_PROVIDER=kafka`，领域事件经 outbox+relay 可靠投递到 Kafka，发布方代码不变。
2. **用量计量异步化**：模型调用用量事件经 Kafka 到 governance 域消费落账，计量不阻塞 Chat 主链路，峰值时靠主题积压削峰。
3. **不丢不重**：outbox 保证业务提交则事件必达；生产者幂等 + 消费端 eventId 去重，把至少一次投递收敛为业务上恰好处理一次。
4. **毒消息隔离**：relay 重试达上限（默认 5 次）转死信主题，主主题不被单条坏消息阻塞，可事后排查重放。
