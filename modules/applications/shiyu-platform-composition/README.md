# shiyu-platform-composition

## 模块职责

平台组合根：各域实现装配、数据库基线/种子幂等初始化、数据保留、配额准入与用量事件监听、Agent-Conversation 桥接。

## 依赖

- 内部模块：shiyu-common-mybatis、shiyu-common-event-spring、shiyu-common-vector-jvector、shiyu-common-storage-redis、shiyu-common-storage-s3 及 iam/agent/conversation/model/memory/knowledge/tooling/governance/education 各 implementation
- 外部关键依赖：Spring Context/JDBC/Tx
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`DatabaseInitializer`、`BaselineUpdateRegistry`、`IdempotentScriptExecutor`、`QuotaGenerationAdmission`、`UsageEventListener`、`AgentConversationService`、`DataRetentionService`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
