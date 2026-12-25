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

- 依赖：只有 `modules/infrastructure/shiyu-common-event-kafka/pom.xml` 直接引入 `spring-kafka`；governance 与 agent 以 optional 依赖 event-kafka 编译其消费端，默认组装不带 Kafka。
- 事件装配：引入模块即切换——默认组装引 `shiyu-common-event-spring`（进程内直发，可选 JDBC outbox）；引入 `shiyu-common-event-kafka` 后其 `KafkaEventAutoConfiguration` 先于 spring 实现装配（producer 工厂字符串序列化、acks=all、幂等开启、delivery.timeout 小于 relay 租约），spring 发布器退让。
- 发布：`common/event/outbox/KafkaOutboxEventPublisher.java`——事件先随业务事务写 outbox，relay 按间隔批量转发信封 JSON 到主题，失败重试、超限进死信主题。
- 消费：governance 域 `usage/config/UsageKafkaConsumerConfiguration.java`（classpath 有 event-kafka 才装配）、`usage/event/UsageMeasurementKafkaConsumer.java`、`UsageMeasurementEventListener.java`、`UsageMeasurementOutboxRelayListener.java`；agent 域 `event/config/AgentKafkaConsumerConfiguration.java`、`event/listener/AgentAuditKafkaConsumer.java`、`AgentAuditOutboxRelayListener.java`（执行日志与审计落库，独立消费组）；composition 层 `integration/governance/UsageEventListener.java`。三种投递模式（进程内/outbox/Kafka）下用量与 Agent/Audit 监听都不丢，payload 顶层 `eventType` 分流。
- 配置开关：无 provider 属性，靠引入模块切换；Kafka 参数 `SHIYU_KAFKA_TOPIC`（默认 `shiyu.domain-events.v1`）、`SHIYU_KAFKA_BOOTSTRAP_SERVERS`（默认 `127.0.0.1:9092`）、`SHIYU_KAFKA_DEAD_LETTER_TOPIC`、`SHIYU_KAFKA_RELAY_INTERVAL_MS`（5000）、`SHIYU_KAFKA_RELAY_BATCH_SIZE`（100）、`SHIYU_KAFKA_MAX_ATTEMPTS`（5）。

## 起到的功能

1. **可选的跨进程事件总线**：默认进程内事件零依赖；多实例/跨服务部署在组装中引入 `shiyu-common-event-kafka`，领域事件经 outbox+relay 可靠投递到 Kafka，发布方代码不变。
2. **用量计量异步化**：模型调用用量事件经 Kafka 到 governance 域消费落账，计量不阻塞 Chat 主链路，峰值时靠主题积压削峰。
3. **不丢不重**：outbox 保证业务提交则事件必达；生产者幂等 + 用量落库唯一约束保证用量恰好记一次。消费去重器（inbox）仅在 outbox/Kafka 或显式 `dedup-enabled=true` 时装配，默认进程内模式不建表；审计落库以信封 eventId 为幂等键（唯一索引），重投冲突跳过，不重复插入。
4. **毒消息隔离**：relay 重试达上限（默认 5 次）转死信主题，主主题不被单条坏消息阻塞，可事后排查重放。
