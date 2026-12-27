# 架构

ShiYu AI（拾羽 AI）是多平台可接入的 AI 智能体平台：自定义 Agent 编排引擎为核心，知识、记忆、工具、模型为平台能力，Education（智能教育）为当前业务扩展。Java 21 / Spring Boot 4.2.1，Maven 多模块，36 个产品模块组装为单个可执行 jar（启动模块 `shiyu-ai-bootstrap`，端口 9000）。

## 模块划分

```text
modules/
  applications/   shiyu-ai-bootstrap（启动/配置） shiyu-ai-web（Web 拦截链/OpenAPI）
                  shiyu-platform-composition（跨域集成/DB 初始化） shiyu-runtime-console（运行时控制台，默认开）
  domains/        agent / conversation / governance / iam / knowledge / memory / model / tooling
                  每域拆 -contract 与 -implementation
  business/       education（-contract / -implementation，开关 shiyu.modules.education.enabled）
  infrastructure/ shiyu-common-foundation / -web / -mybatis / -storage(+s3/redis) / -vector(+jvector/pgvector) / -event(+spring/kafka) / -thread
  shared/         shiyu-shared-kernel（租户/用户上下文等共享内核）
```

依赖方向：implementation → 本域 contract + 其他域 contract + infrastructure；contract 不依赖 implementation；跨域集成（会话↔Agent、用量汇聚、DB 初始化）收口在 `shiyu-platform-composition`，域之间不直接互引实现。

各域职责：

- **agent**：图编排执行（LangGraph4j）、Agent 定义/版本/发布、暂停恢复、工具审批、意图、提示词、AiApp、评测。
- **conversation**：会话/消息树、GenerationRun 生命周期、SSE 事件、聊天产品（角色/人设/世界书/群聊）。
- **model**：模型平台/模型配置、LangChain4j 适配、ChatEngine、Embedding；平台密钥 AES-GCM 加密。
- **knowledge**：知识空间/文档/知识点、异步摄入分块、Lucene+JVector 混合检索、索引重建、检索评测。
- **memory**：MAGMA 记忆（Temporal/Semantic/Causal/Entity 四图），只引用来源消息不复制聊天。
- **tooling**：内置工具、MCP 工具、插件市场与安装。
- **iam**：用户/角色/菜单/租户/字典、登录注册、Sa-Token 鉴权。
- **governance**：用量记录、配额预留/结算、用量 WebSocket 推送。
- **education**：课程/章节/题库/考试/练习/学习计划/AI 辅学。

## contract / implementation

contract 放对外接口、DTO、领域事件与端口（port），implementation 放应用服务、持久化、Web Controller 与基础设施适配。其他域只能依赖 contract，替换实现不影响调用方；架构测试（ArchUnit）校验分层与依赖方向。

## 租户隔离

共享库共享表 + `tenant_id` 列：

- 请求入口 `UserContextInterceptor`（shiyu-ai-web）从 Sa-Token Session 取当前租户，建立 `TenantScope`（shiyu-shared-kernel，ThreadLocal）。
- MyBatis-Flex 经 `ContextTenantFactory` 自动给查询拼租户条件，`TenantConsistencyListener` 校验写入租户一致；无租户上下文时 fail-closed 拒绝执行。
- 跨租户读必须显式走无租户条件入口（如平台级用量汇总），不允许隐式穿透。
- 向量/全文索引按租户+空间+版本隔离命名空间；用量 WebSocket 广播按租户过滤。
- 异步线程经上下文传播装饰器携带用户/租户，禁止裸线程池丢上下文。

## 事件与上下文

- 域内事件：Spring 应用事件 + `@TransactionalEventListener`，如 Agent 执行开始/完成/失败、审计事件（agent 域 `event/` 包）。
- 跨域用量：conversation/model 产生 UsageMeasurement 事件，governance 监听落库并推 WebSocket；事件 provider 可切换 in-process（默认）/ Kafka（outbox 中继，`shiyu.infrastructure.event` 配置）。
- 上下文：`TenantScope` + 用户上下文 ThreadLocal，Web 拦截器建立、请求结束清理；Agent 节点执行、工具调用、模型调用全程携带租户/用户/会话标识做计量与审计。
- 流式：Chat/Agent 执行经 SSE 推送增量与节点事件；用量页经 WebSocket 实时刷新。

## 技术文档

- [LangGraph4j](langgraph4j/README.md) · [LangChain4j](langchain4j/README.md) · [Spring Boot](spring-boot/README.md)
- [Sa-Token](sa-token/README.md) · [MyBatis-Flex](mybatis-flex/README.md) · [数据库](database/README.md)
- [Lucene](lucene/README.md) · [JVector](jvector/README.md) · [Caffeine](caffeine/README.md)
