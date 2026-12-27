# 使用与部署

## 环境

- JDK 21、Maven 3.9+（构建）；运行只需 JRE 21。
- 默认 H2 嵌入式库，零外部依赖即可启动；生产可切 PostgreSQL / MySQL。

## 构建与启动

```bash
mvn -Dmaven.test.skip=true package -pl modules/applications/shiyu-ai-bootstrap -am
APP_HOME=/data/shiyu-home java -jar modules/applications/shiyu-ai-bootstrap/target/*.jar --spring.profiles.active=prod,h2
```

- 服务端口 9000（`server.port`，windows profile 可用 `SHIYU_SERVER_PORT`）。
- `APP_HOME` 是持久化目录：H2 数据文件、上传文件、向量/全文索引都在其下，部署时必须显式指定并挂持久卷；不设时回退本地 `runtime/dev`。
- 首次启动幂等执行建表 + 种子 + augment 脚本；重启复用已有数据，用户改过的种子值不覆盖。老数据不兼容时启动报错，按提示手动删除旧数据目录后重启。

## 关键配置（环境变量）

| 变量 | 说明 | 默认 |
|---|---|---|
| `APP_HOME` | 持久化目录 | 本地 runtime/dev |
| `SHIYU_DB_URL` / `SHIYU_DB_USERNAME` / `SHIYU_DB_PASSWORD` | 外部数据库（postgresql/mysql profile） | 密码无默认，必须提供 |
| `SHIYU_H2_POOL_SIZE` | H2 连接池大小 | 见部署配置 |
| `SHIYU_H2_CONSOLE_ENABLED` | H2 控制台 `/h2`（仅本机） | true（prod 为 false） |
| `SHIYU_API_DOCS_ENABLED` | OpenAPI/Swagger UI | true（prod 为 false） |
| `SHIYU_CONSOLE_ENABLED` | 运行时控制台 | true（prod 为 false） |
| `SHIYU_AI_PLATFORM_KEY_ENCRYPTION_KEY` | 平台 API Key 加密密钥，变更后旧密文不可解 | 空（部署必设） |
| `AI_OPENAI_BASE_URL` / `AI_OPENAI_API_KEY` / `AI_OPENAI_MODEL` | OpenAI 兼容默认平台 | api.openai.com / 空 / gpt-4o-mini |
| `AI_DEEPSEEK_*` | DeepSeek 默认配置 | api.deepseek.com / 空 / deepseek-flash |
| `SHIYU_AI_ALLOW_PRIVATE_BASE_URLS` | 平台 baseUrl 放行内网地址（SSRF 防护，Ollama 不受影响） | false |
| `SHIYU_VECTOR_STORE_TYPE` | 向量存储 jvector/inmemory/pgvector | jvector |
| `SHIYU_STORAGE_TYPE` | 文件存储 local/s3/minio/aliyun-oss/tencent-cos | local |
| `SHIYU_MODULE_EDUCATION_ENABLED` | 教育模块开关 | true |
| `SHIYU_AGENT_PAUSED_RETENTION` / `_MAX` | 暂停执行内存保留时长/上限 | 30m / 1000 |

模型平台也可在管理后台维护（平台 + 模型 + 默认模型），密钥加密存储；自托管内网端点（vLLM/LM Studio）需开 `SHIYU_AI_ALLOW_PRIVATE_BASE_URLS=true`，云元数据/链路本地地址恒拒绝。

## 注册与登录

- 登录：`POST /api/iam/auth/login`（用户名+密码+图形验证码 `GET /api/iam/auth/captcha`）。
- 注册：`POST /api/iam/auth/register`。前端先查 `GET /api/iam/auth/register-options`：
  - 未配置邮箱发送通道时：用户名+密码+图形验证码即可注册，邮箱可选。
  - 配置了邮箱通道时：强制邮箱+邮箱验证码+图形验证码。
- 种子管理员首次登录强制改密；新注册用户进入默认租户、普通用户角色。
- 找回密码/验证码登录依赖邮箱或短信发送通道，未配置时 fail-closed 不可用。
- 公开部署注意：开放注册意味着任何人可注册并消耗服务端配置的模型额度，公开演示前请评估是否关闭注册或限制默认租户权限。

## 部署形态

- **单机/单容器**：前端静态文件 + 后端 jar + H2，`APP_HOME` 挂持久卷（如魔搭 Docker Studio 单容器：nginx 托管前端并反代 `/api/`、`/ws/` 到后端 9000，SSE 需关代理缓冲）。
- **生产**：后端 jar + PostgreSQL（可带 pgvector），文件存储切 S3/MinIO，事件切 Kafka、Redis 按需开启（`application-external-infra.yml`）。
- 前端为独立仓库 shiyu-ui（Vue 3 + Naive UI），生产构建以同源 `/api` 访问后端。
