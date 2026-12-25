# LangChain4j

版本：1.25.0（根 `pom.xml` 的 `langchain4j.version`，经 `langchain4j-bom` 管理）

## 作用

Java 的 LLM 应用开发库：以统一接口屏蔽各模型厂商差异。核心概念：`ChatModel` / `StreamingChatModel`（同步/流式对话）、`EmbeddingModel`（文本向量化）、消息模型（System/User/Ai/ToolExecutionResultMessage）、工具调用（ToolSpecification）、结构化输出、RAG 组件（ContentRetriever 等）。同一套代码可切换 OpenAI、DeepSeek、Ollama 等 OpenAI 兼容端点。

## 怎么使用

- 建模型：`OpenAiChatModel.builder().baseUrl(...).apiKey(...).modelName(...).build()`；本地模型用 `OllamaChatModel`；流式用对应的 Streaming 变体并传 `StreamingChatResponseHandler`（onPartialResponse/onCompleteResponse/onError）。
- 对话：`model.chat(messages)` 或 `model.chat(ChatRequest)`，返回 `ChatResponse`（含 token 用量、finishReason、工具调用请求）。
- 工具调用：在请求中附 `ToolSpecification` 列表，模型返回 `ToolExecutionRequest`，执行后以 `ToolExecutionResultMessage` 回填再请求。
- 向量化：`embeddingModel.embed(text)` / `embedAll(segments)` 返回向量。
- HTTP 层可替换：通过 `HttpClientBuilder` 注入自定义客户端（超时、取消、代理）。

## 项目中哪里引用

仅 `shiyu-model-implementation` 引入，其余模块只依赖 model 域的 contract 接口：

- `infrastructure/adapter/AbstractModelAdapter.java`、`adapter/impl/GenericPlatformAdapter.java`、`DeepSeekPlatformAdapter.java`、`OllamaPlatformAdapter.java`：按平台构建 ChatModel/StreamingChatModel。
- `infrastructure/port/ModelAdapter.java`、`infrastructure/service/ModelManager.java`：平台/模型注册与选取。
- `infrastructure/chat/impl/ChatEngineImpl.java`：对话执行引擎（同步/流式、用量事件）。
- `infrastructure/chat/cancellation/CancellableJdkHttpClient.java` / `CancellableJdkHttpClientBuilder.java`：可取消的 JDK HttpClient 适配，支撑生成取消与超时。
- `infrastructure/embedding/impl/LangChain4jEmbeddingService.java`：Embedding 服务（本地 BGE-small-zh-v1.5 ONNX 为主）。

## 起到的功能

1. **多平台接入**：硅基流动、DeepSeek、OpenAI 兼容端点、Ollama 本地模型统一走同一调用面，平台/模型在管理后台配置、密钥 AES-GCM 加密存储。
2. **真流式输出**：StreamingChatModel 的增量 token 经 ChatEngine 转 SSE，含 reasoning 增量区分；取消时中断底层 HTTP 请求。
3. **工具调用**：Agent 工具节点把工具规格传给模型，解析 ToolExecutionRequest 后执行内置工具/MCP 工具并回填结果。
4. **向量化**：知识文档分块、记忆事件的 embedding 生成，维度默认 512，喂给 JVector/Lucene 混合检索。
5. **用量计量**：ChatResponse 的 token 用量转治理域 usage 事件，做配额预留/结算与用量统计。
