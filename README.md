# ShiYu AI · 拾羽 AI

> **多平台可接入的 AI 智能体平台** — 以 Agent 图编排为核心，接入多个 LLM 平台，快速构建业务智能体。
> 当前业务扩展：**Education（智能教育 / K12）**。前端仓库：[ShiRuYu/shiyu-ui](https://github.com/ShiRuYu/shiyu-ui)（Vue 3 + Naive UI）。

[English](README.en.md)

---

## 项目定位

拾羽 AI 不是单一功能的 AI 应用，而是一个**可接入多 LLM 平台、以自定义 Agent 为核心、向多个业务方向扩展**的智能体平台：

- **模型层**统一接入 OpenAI 兼容接口、Ollama 等平台，业务只认「默认平台 / 指定模型」，不绑定厂商。
- **Agent 层**用可视化图编排（节点 + 边 JSON）定义智能体，改图不改代码，支持版本发布、暂停/恢复、工具人工审批。
- **能力层**提供知识库 RAG、MAGMA 长期记忆、工具与插件、会话与生成生命周期、用量治理。
- **业务层**当前为 Education（学习、练习、考试、AI 辅学），新业务以独立域接入，不侵入平台核心。
- **租户层**共享库共享表多租户，`tenant_id` 全链路隔离，失败关闭（fail-closed）。

```text
模型平台 ──> Model ──> Agent 编排 ──> Education（业务层）
                          │
                          ├─ Knowledge（RAG） / Memory（MAGMA） / Tooling（工具·插件）
Conversation：会话与生成生命周期    IAM：用户·租户·权限    Governance：用量与配额
```

## 架构

Maven reactor 共 **38 个项目**：根 POM + 36 个产品模块 + 1 个架构测试模块。**9 个域**（agent、conversation、education、governance、iam、knowledge、memory、model、tooling）各自拆分为 `-contract`（对外接口与 DTO）与 `-implementation`（实现），域间只依赖 contract，不依赖实现。

| 层 | 模块 | 职责 |
|---|---|---|
| 应用 | `shiyu-ai-bootstrap` | 启动入口（`ShiyuBootstrapApplication`）、profile 与数据初始化 |
| 应用 | `shiyu-ai-web` | Web 装配、全局异常与接口聚合 |
| 应用 | `shiyu-platform-composition` | 平台模块组合装配 |
| 应用 | `shiyu-runtime-console` | 运行时控制台（默认开启，`SHIYU_CONSOLE_ENABLED=false` 关闭；prod 默认关闭） |
| 域 | `shiyu-agent-*` | Agent 图编排、执行引擎、检查点、暂停/恢复、工具审批 |
| 域 | `shiyu-conversation-*` | 会话、消息树、生成运行（GenerationRun）、SSE 事件 |
| 域 | `shiyu-knowledge-*` | 知识空间、文档摄取、混合检索 RAG、知识图谱关系 |
| 域 | `shiyu-memory-*` | MAGMA 长期记忆（Temporal/Semantic/Causal/Entity 四图） |
| 域 | `shiyu-model-*` | 模型平台接入、路由、流式调用、本地 embedding |
| 域 | `shiyu-tooling-*` | 内置工具、MCP、插件市场与插件加载 |
| 域 | `shiyu-iam-*` | 用户、租户、角色、菜单、权限、注册登录 |
| 域 | `shiyu-governance-*` | 用量记录、配额预留/结算、限流 |
| 业务 | `shiyu-education-*` | 学习、练习、考试、AI 辅学、学情统计 |
| 基础设施 | `shiyu-common-foundation` | 基础类型、异常、工具 |
| 基础设施 | `shiyu-common-web` | Web 通用层、统一响应、错误码 |
| 基础设施 | `shiyu-common-mybatis` | MyBatis-Flex 配置、租户条件注入 |
| 基础设施 | `shiyu-common-vector` | 向量存储契约（SPI、模型、配置） |
| 基础设施 | `shiyu-common-vector-jvector` | 默认向量实现（JVector / InMemory） |
| 基础设施 | `shiyu-common-vector-pgvector` | pgvector 向量实现（引入后优先） |
| 基础设施 | `shiyu-common-storage` | 文件存储契约与本地实现、断点续传、本地回退存储、嵌入式备份 |
| 基础设施 | `shiyu-common-storage-s3` | S3 兼容文件存储实现（s3/minio/aliyun-oss/tencent-cos，引入后按 type 装配） |
| 基础设施 | `shiyu-common-storage-redis` | Redis 租约/幂等/限流实现（provider=redis 时装配） |
| 基础设施 | `shiyu-common-event` | 领域事件契约（发布接口、事件模型、outbox/去重契约） |
| 基础设施 | `shiyu-common-event-spring` | 默认事件实现（进程内直发 / JDBC outbox relay） |
| 基础设施 | `shiyu-common-event-kafka` | Kafka 事件实现（outbox relay 到 Kafka，引入后优先） |
| 基础设施 | `shiyu-common-thread` | 线程池与上下文传播 |
| 共享 | `shiyu-shared-kernel` | 跨域共享内核类型 |
| 测试 | `shiyu-architecture-tests` | ArchUnit 架构边界校验 |

每个模块根目录有自己的 `README.md`，说明职责、依赖与关键类。

## 核心能力

### Agent 编排、暂停/恢复与工具审批
- 前端拖拽定义的图（LLM、工具、检索、意图、条件等节点 + 边）运行时编译执行，支持版本快照发布与回滚。
- **暂停/恢复**：只改状态、不杀线程——节点边界协作停止，检查点（状态快照 + 下一节点）持久化到 DB，内存 TTL 保留热状态，可跨请求恢复。
- **工具审批**：高风险工具节点执行前拦截，人工批准后从检查点续跑，拒绝取消整轮；批准内容与执行内容以哈希信封绑定。
- 流式执行逐节点推送事件（Trace），同步执行直接返回最终 `content`，供 App 调用。

### 知识库 RAG（混合检索）
- 知识空间成员授权、文档上传/URL 导入、异步摄取（解析 → 中文分块 → embedding → 索引发布）、版本与去重。
- 检索模式：`KEYWORD` / `VECTOR` / `HYBRID`（默认）；混合检索 = 向量 + Lucene BM25（SmartChineseAnalyzer）+ RRF 融合，可选 rerank，结果带引用片段。
- 本地 BGE-small-zh-v1.5 ONNX embedding，开箱可用；索引缺失时降级检索不中断 Agent 链。

### MAGMA 记忆
- 原始交互（Conversation）与派生记忆（Memory）分离：记忆只引用来源消息，不复制完整聊天。
- 统一事件节点承载 Temporal、Semantic、Causal、Entity 四类关系，支持向量/关键词/时间联合锚点与带来源路径的上下文召回。

### 模型平台
- 多平台接入（OpenAI 兼容、Ollama 等），平台凭据 AES-GCM 加密存储；唯一默认平台 + 默认模型，Agent 未指定时自动走默认。
- 真流式输出（含 reasoning delta 区分），用量事件统一记录。
- 平台 `baseUrl` 与 URL 导入有 SSRF 防护（私网地址默认拒绝，Ollama 例外）。

### 教育（Education）
- 学习路径、练习、考试（组卷/发布/作答/判分）、AI 辅学（意图 → RAG → LLM）、学情统计；公式 Markdown + LaTeX 渲染在前端完成。

### IAM 与多租户
- 用户、租户、角色、菜单、权限码；共享表 `tenant_id` 隔离，租户上下文失败关闭，跨租户读取走显式路径。
- 注册：配置邮箱通道时严格邮箱验证码；未配置时用户名 + 密码 + 图形验证码即可注册。找回密码在无发送器时失败关闭。

### 治理配额
- 租户级配额预留/结算（默认每日 1,000,000 tokens、并发 8、RPM 120），用量 WebSocket 实时推送且按租户隔离广播。

### 工具与插件
- 内置工具（计算器等）+ MCP 接入；插件市场支持内置插件一键安装运行，外部 JAR 插件需签名校验。

## 技术栈

| 技术 | 版本 | 作用 | 详细文档 |
|---|---|---|---|
| Java | 21 | 运行语言与基础平台 | — |
| Spring Boot | 4.2.1 | 应用框架、自动配置、Web/校验/事务 | [docs/spring-boot/README.md](docs/spring-boot/README.md) |
| LangGraph4j | 1.9.15 | Agent 状态图编排、检查点、暂停/恢复 | [docs/langgraph4j/README.md](docs/langgraph4j/README.md) |
| LangChain4j | 1.25.0 | LLM 平台接入、流式调用、本地 embedding | [docs/langchain4j/README.md](docs/langchain4j/README.md) |
| Sa-Token | 1.46.0 | 登录认证、权限校验、会话管理 | [docs/sa-token/README.md](docs/sa-token/README.md) |
| MyBatis-Flex | 1.11.8 | ORM、租户条件注入（底层 MyBatis 3.5.20） | [docs/mybatis-flex/README.md](docs/mybatis-flex/README.md) |
| Lucene | 10.6.1 | BM25 关键词检索（中文分词） | [docs/lucene/README.md](docs/lucene/README.md) |
| JVector | 4.0.1 | 纯 Java HNSW 向量索引（默认向量后端） | [docs/jvector/README.md](docs/jvector/README.md) |
| H2 | 2.6.260 | 默认嵌入式数据库，零依赖启动 | [docs/database/README.md](docs/database/README.md) |
| PostgreSQL | 驱动 42.7.15 | 生产可选外部库（含 pgvector 向量后端） | [docs/postgresql/README.md](docs/postgresql/README.md) |
| MySQL | 驱动 26.10.0 | 生产可选外部库（要求 MySQL Server 8.4+） | [docs/database/README.md](docs/database/README.md) |
| Caffeine | 3.3.1 | 本地缓存（暂停热状态、模型路由等） | [docs/caffeine/README.md](docs/caffeine/README.md) |
| springdoc-openapi | 3.3.0 | OpenAPI 文档生成（Swagger UI 默认开启，prod 关闭） | [docs/spring-boot/README.md](docs/spring-boot/README.md) |
| Redis | Boot BOM | 可选分布式状态：幂等/租约/限流（默认关闭） | [docs/redis/README.md](docs/redis/README.md) |
| Kafka | Boot BOM | 可选事件总线：outbox 可靠投递、用量异步计量 | [docs/kafka/README.md](docs/kafka/README.md) |
| S3 对象存储 | SDK 2.61.4 | 可选文件存储：S3/MinIO/OSS/COS 兼容 | [docs/s3/README.md](docs/s3/README.md) |
| Reactor | Boot BOM | 流式管道：LLM 增量输出、Agent 事件 SSE | [docs/reactor/README.md](docs/reactor/README.md) |
| 可观测性 | Boot BOM | Micrometer/Prometheus/OpenTelemetry/Actuator（profile 开启） | [docs/observability/README.md](docs/observability/README.md) |

> 注：根 POM 引入了 Spring AI 2.1.1 BOM 仅作版本管理，**当前无模块实际使用 Spring AI**；模型层实际实现是 LangChain4j + LangGraph4j。

## 快速启动

环境：JDK 21、Maven 3.9+。默认 profile 为 `dev`（含 `ai,h2`），使用嵌入式 H2，零外部依赖即可启动：

```bash
mvn -Dmaven.test.skip=true package
java -jar modules/applications/shiyu-ai-bootstrap/target/*.jar
# 服务端口 9000；OpenAPI: http://localhost:9000/v3/api-docs
```

- 首次启动自动执行 schema + 种子数据初始化；每次启动幂等重跑种子脚本，已有数据不覆盖。
- 种子管理员首次登录强制改密。
- 切换外部数据库：`SPRING_PROFILES_ACTIVE=prod,postgresql`（或 `mysql`），连接信息走环境变量。
- Swagger UI / H2 控制台默认开启（prod profile 默认关闭），可用环境开关关闭。

## 部署概要

- **单机最小部署**：前端静态文件 + 后端 jar + H2/PostgreSQL；Redis 默认关闭，Kafka 可选。邮箱/短信发送器未配置时，找回密码与验证码登录失败关闭，注册走放宽路径。
- **容器部署**：单容器内 nginx 托管前端并反代 `/api/`、`/ws/` 到后端 9000，数据目录挂持久卷；SSE 需关闭代理缓冲以保证流式增量渲染。
- 模型平台凭据加密密钥、平台 API Key 等敏感配置一律走环境变量 / Secrets，不进仓库。

详细使用与部署见 [docs/usage.md](docs/usage.md)。

## 文档索引

- [docs/architecture.md](docs/architecture.md) — 架构总览：模块依赖、租户隔离、事件与上下文
- [docs/usage.md](docs/usage.md) — 使用与部署手册
- [docs/api.md](docs/api.md) — API 参考入口
- 技术文档（作用 / 使用方式 / 项目引用 / 起到的功能），每项技术一个目录：
  - [Spring Boot](docs/spring-boot/README.md) · [LangGraph4j](docs/langgraph4j/README.md) · [LangChain4j](docs/langchain4j/README.md)
  - [Sa-Token](docs/sa-token/README.md) · [MyBatis-Flex](docs/mybatis-flex/README.md) · [Lucene](docs/lucene/README.md) · [JVector](docs/jvector/README.md)
  - [数据库 H2/PostgreSQL/MySQL](docs/database/README.md) · [Caffeine](docs/caffeine/README.md) · [Redis](docs/redis/README.md) · [PostgreSQL](docs/postgresql/README.md)
  - [Kafka](docs/kafka/README.md) · [S3](docs/s3/README.md) · [Reactor](docs/reactor/README.md) · [Observability](docs/observability/README.md)
