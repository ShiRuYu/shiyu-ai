# Reactor

版本：由 Spring Boot 4.2.1 BOM 管理（`io.projectreactor:reactor-core`，无单独版本属性）

## 作用

Project Reactor 是 JVM 响应式编程库（Reactive Streams 规范实现）：以 `Flux<T>`（0..N 个元素流）与 `Mono<T>`（0..1 个）表达异步数据流，支持背压（backpressure，消费者按需拉取防溢出）、丰富的流操作符（map/flatMap/filter/merge/timeout/retry）与调度器切换。它是 Spring WebFlux 的底座，也常在 MVC 应用中单独用作流式管道——把 LLM 逐 token 输出、节点事件等「随时间到达的数据」建模为可组合、可取消的流。

## 怎么使用

- 建流：`Flux.just(...)`、`Flux.fromIterable(...)`、`Flux.interval(Duration)`（心跳/轮询）、`Flux.create(sink -> ...)`（桥接回调式 API，如模型流式回调）。
- 变换：`map` 同步变换、`flatMap` 异步展开、`filter`、`takeUntil`、`timeout`、`onErrorResume` 兜底。
- 订阅与取消：流是冷的，`subscribe()` 后才执行；返回的 `Disposable` 可取消上游（如用户停止生成时中断模型调用）。
- 线程：`subscribeOn`/`publishOn(Schedulers.boundedElastic())` 把阻塞工作移出事件线程；阻塞调用不要直接放在流的回调里。
- 对外输出：Spring MVC 中返回 `Flux<ServerSentEvent<T>>` 即 SSE 流式响应。

## 项目中哪里引用

- 依赖：`modules/domains/model/shiyu-model-contract/pom.xml` 引入 `reactor-core`（契约层即以 Flux 定义流式接口），其余模块经传递依赖使用。
- 模型契约：`model/contract/api/ChatEngine.java` 的 `Flux<ChatResponse> stream(ChatRequest)`——所有模型平台流式调用的统一签名；实现侧如 `DeepSeekHttpProvider` 把 HTTP SSE 逐块转成 Flux。
- Agent 执行：`agent/implementation/runtime/port/AgentRuntime.java`、`service/AgentRuntimeImpl.java`、`service/AgentExecutionStreamOrchestrator.java`、`service/AgentExecutionLifecycle.java` 以 Flux 推送节点事件；`web/ExecutionController.java`、`web/AiRuntimeController.java` 对外输出。
- 会话生成：`conversation/implementation/application/GenerationExecution.java`、`GenerationRunner.java` 管理生成流生命周期；`web/controller/GenerationController.java` 返回 `Flux<ServerSentEvent<GenerationEvent>>`（含 `Flux.interval` 心跳保活），`OpenAiCompatibleController.java` 输出 OpenAI 兼容流式响应。
- 组合层：`shiyu-platform-composition` 的 `integration/agent/AgentConversationController.java`、`AgentConversationService.java` 汇聚 Agent 事件流给前端。

## 起到的功能

1. **LLM 真流式输出**：模型逐 token/逐块产出经 Flux 直达前端 SSE，用户边生成边看到内容（含思考增量与正文增量区分），而非等整段完成。
2. **Agent 节点事件流**：图执行中 MODEL_STARTED、TOOL_COMPLETED、RUN_COMPLETED 等事件以流形式实时推送，前端展示执行进度与 Trace。
3. **可取消**：用户停止生成/断开连接时取消订阅，向上游传播中断模型调用与节点执行，省 token 不空跑。
4. **背压与心跳**：慢消费者不会被事件淹没；`Flux.interval` 心跳保活长连接，穿过网关/代理不被空闲断开（部署侧另需关 SSE 缓冲）。
5. **统一流式契约**：契约层以 Flux 定义接口，模型、Agent、会话、组合层各段可独立替换实现，流语义一致。
