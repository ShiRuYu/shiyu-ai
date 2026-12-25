# shiyu-agent-implementation

## 模块职责

Agent 编排引擎实现：图编译与执行、节点（LLM/工具/检索/意图/条件）、暂停恢复、工具审批、检查点持久化、评测。

## 依赖

- 内部模块：shiyu-agent-contract、shiyu-shared-kernel、shiyu-common-foundation、shiyu-common-web、shiyu-common-mybatis、shiyu-model-contract、shiyu-knowledge-contract、shiyu-memory-contract、shiyu-tooling-contract
- 外部关键依赖：LangGraph4j、Guava、Caffeine、Sa-Token
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

节点配置类 `LlmCallConfig`、`ToolCallConfig`、`RagRetrievalConfig`、`IntentConfig`、`ConditionConfig` 等；`EvaluationService`。图执行细节见根 README 引用的 LangGraph4j 技术文档。

## 相关文档

- [项目根 README](../../../../README.md)
- [项目文档 docs](../../../../docs/)
