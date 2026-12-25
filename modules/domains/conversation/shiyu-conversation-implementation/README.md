# shiyu-conversation-implementation

## 模块职责

会话与生成生命周期实现：会话/消息、提示组装、生成后处理、OpenAI 兼容接口、角色/人设/世界书。

## 依赖

- 内部模块：shiyu-conversation-contract、shiyu-model-contract、shiyu-agent-contract、shiyu-common-foundation、shiyu-common-web、shiyu-common-mybatis
- 外部关键依赖：Caffeine、Spring Web
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`ConversationService`、`ConversationMessageService`、`PromptAssemblyService`、`ConversationController`、`GenerationController`、`OpenAiCompatibleController`

## 相关文档

- [项目根 README](../../../../README.md)
- [项目文档 docs](../../../../docs/)
