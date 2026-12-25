# LangGraph4j

版本：1.9.15（根 `pom.xml` 的 `langgraph4j.version`，经 `langgraph4j-bom` 管理）

## 作用

LangGraph 的 Java 实现：以状态图（StateGraph）编排 LLM 应用。核心概念：节点（处理单元）、边（流转）、条件边（按状态路由）、共享状态（节点间传递的 Map）、检查点（状态快照持久化，支持中断后恢复）、流式输出。适合多步推理、工具调用循环、人工介入等有状态 Agent 流程。

## 怎么使用

- 定义状态：`AgentState` 子类 / Map，声明各字段的合并策略（覆盖/追加）。
- 建图：`StateGraph` 添加节点 `addNode(name, nodeAction)`、边 `addEdge`、条件边 `addConditionalEdges`（路由函数返回下一节点名）、入口 `addEdge(START, ...)`、出口 `END`。
- 编译：`graph.compile(CompileConfig)`，可挂 CheckpointSaver、interruptBefore/After 节点中断点。
- 执行：`invoke(inputs, config)` 同步取最终状态；`stream(inputs, config)` 异步流式逐节点输出；`RunnableConfig` 带 threadId 区分会话检查点。
- 检查点：CheckpointSaver 接口（MemorySaver / 自定义 DB 实现），保存状态快照 + 下一节点；恢复时以同一 threadId 再次 invoke 即从断点续跑。
- 人工介入：interruptBefore 指定节点暂停，外部改状态/批准后 resume。

## 项目中哪里引用

- 仅 `shiyu-agent-implementation` 引入 `langgraph4j-core`；`shiyu-ai-bootstrap` 的 `AgentCancellationFilter` 引用其异常类型做日志过滤。
- `graph/StateGraphBuilder.java`：Graph JSON → StateGraph 编译（节点注册、边/条件边）。
- `graph/Graph.java`：图定义与校验。
- `runtime/service/AgentExecutor.java`：同步执行 `invokeFinal()`、检查点续跑。
- `runtime/service/AgentExecutionStreamOrchestrator.java`：流式执行、节点事件转 SSE。
- `checkpoint/AgentGraphCheckpointSaver.java`：自定义 CheckpointSaver，检查点落 DB。

## 起到的功能

1. **可视化编排落地**：前端拖拽的节点/边 JSON 运行时编译成图，LLM、工具、检索、意图、条件节点统一调度，改图不改代码。
2. **状态传递**：query、检索结果、工具结果、中间变量在节点间通过共享状态流转，条件边按意图分类结果路由到不同分支。
3. **暂停/恢复**：节点边界协作停止 + 检查点持久化，长任务可暂停、跨请求/重启恢复，内存 TTL 保留热状态（默认 30 分钟、上限 1000，见 `application.yml` 的 `shiyu.agent.execution`）。
4. **工具审批**：工具节点执行前拦截，合成检查点暂停，人工批准后从检查点恢复、拒绝取消整轮。
5. **流式与可观测**：逐节点事件转 SSE/Trace（MODEL_STARTED、TOOL_COMPLETED、RUN_COMPLETED 等），前端实时看执行进度。
6. **同步调用**：App 同步执行走 `invokeFinal()` 取最终 content。
