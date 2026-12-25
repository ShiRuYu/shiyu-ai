# shiyu-agent-implementation

## 模块职责

Agent 编排引擎实现：图编译与执行、节点（LLM/工具/检索/意图/条件）、暂停恢复、工具审批、检查点持久化、评测。

## 依赖

- 内部模块：shiyu-agent-contract、shiyu-shared-kernel、shiyu-common-foundation、shiyu-common-web、shiyu-common-mybatis、shiyu-common-event、shiyu-common-event-kafka（optional）、shiyu-model-contract、shiyu-knowledge-contract、shiyu-memory-contract、shiyu-tooling-contract
- 外部关键依赖：LangGraph4j、Guava、Caffeine、Sa-Token
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

节点配置类 `LlmCallConfig`、`ToolCallConfig`、`RagRetrievalConfig`、`IntentConfig`、`ConditionConfig` 等；`EvaluationService`。图执行细节见根 README 引用的 LangGraph4j 技术文档。

事件消费：Agent 执行 / 审计事件经 `DomainEventPublisher` 发布，三种投递模式都不丢——进程内直发由 `AgentEventListener`/`AuditEventListener` 异步入口处理，JDBC outbox（`outbox-enabled=true`）由 `AgentAuditOutboxRelayListener` 同步处理，Kafka（引入 event-kafka）由 `AgentAuditKafkaConsumer` 以独立消费组同步处理；outbox/Kafka 失败抛回重试/死信。审计落库以信封 eventId 为幂等键（唯一索引），重投冲突跳过，不重复插入。

## 相关文档

- [项目根 README](../../../../README.md)
- [项目文档 docs](../../../../docs/)
