# shiyu-model-implementation

## 模块职责

模型平台实现：多平台接入与路由、LangChain4j 适配、本地 BGE 嵌入、模型网关接口。

## 依赖

- 内部模块：shiyu-model-contract、shiyu-shared-kernel、shiyu-common-mybatis、shiyu-common-web、shiyu-common-foundation
- 外部关键依赖：LangChain4j（OpenAI/Ollama/Reactor/JDK HTTP）、BGE-small-zh 嵌入、Caffeine、Sa-Token
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`AiPlatformService`、`AiModelService`、`LangChain4jEmbeddingService`、`AiPlatformController`、`ModelGatewayController`

## 相关文档

- [项目根 README](../../../../README.md)
- [项目文档 docs](../../../../docs/)
