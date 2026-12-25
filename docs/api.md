# 接口参考

## OpenAPI 入口

接口文档默认关闭，开发/联调时开启：

```bash
SHIYU_API_DOCS_ENABLED=true java -jar <bootstrap.jar>
```

- OpenAPI JSON：`http://localhost:9000/v3/api-docs`
- Swagger UI：`http://localhost:9000/swagger-ui/index.html`
- 分组：default（全部）、auth、agent、conversation、education、knowledge、model、usage、plugin、memory（见 `application.yml` 的 `springdoc.group-configs`）。
- 鉴权：除登录/注册/验证码等公开接口外，请求头带 Sa-Token 登录 Token；无权限返回 403，未登录 401。统一响应包装 `Result<T>`（含 traceId），业务错误带稳定错误码。

## 主要接口域

| 域 | 路径前缀 | 内容 |
|---|---|---|
| IAM | `/api/iam/auth`、`/api/iam/users`、`/roles`、`/menus`、`/tenants`、`/dicts`、`/files` | 登录注册、用户/角色/菜单/租户/字典、文件 |
| Agent | `/api/agent/agents`、`/versions`、`/executions`、`/intents`、`/evaluations` | Agent 定义/版本发布、执行（含暂停/恢复/审批）、意图、评测、提示词、AiApp |
| Conversation | `/api/conversation/conversations`、`/messages`、`/generations`、`/chat-products`、`/prompts` | 会话/消息、生成生命周期（SSE）、聊天产品 |
| Model | `/api/model/platforms`、`/model-configurations` | 模型平台/模型配置、模型网关 |
| Knowledge | `/api/knowledge/spaces`、`/audits`、`/evaluations`、`/ingestion-jobs`、`/system` | 知识空间/文档/知识点、检索、摄入任务、评测 |
| Memory | `/api/memory` | MAGMA 记忆查询与召回 |
| Tooling | `/api/tooling/plugins`、`/tools/mcp` | 插件市场/安装、MCP 工具 |
| Governance | `/api/governance/usage`、`/platform/usage` | 用量统计（WebSocket 实时推送） |
| Education | `/students`、`/course`、`/chapter`、`/question`、`/exam`、`/student-learning`、`/student-tutor`、`/study-plan`、`/wrong-question`、`/review`、`/recommend`、`/analytics` 等 | 学生/课程/题库/考试/学习/辅学/计划/错题/复习/推荐/分析 |

流式接口：Chat 生成与 Agent 执行走 SSE（增量 token、节点事件）；用量更新走 WebSocket。分页参数 `pageNum/pageSize`，pageSize 上限 100。

具体字段与示例以运行时 OpenAPI 为准；前端契约快照在 shiyu-ui 仓库 `tests/contracts/`。
