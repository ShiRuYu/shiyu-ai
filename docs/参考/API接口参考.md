# API 接口参考

> 本文档由 `scripts/docs/generate_reference_docs.py` 从 SpringDoc OpenAPI 自动生成。
> 生成源：`/tmp/shiyu-run2/openapi.json`；OpenAPI：`3.1.0`；服务版本：`0.1`。

## 契约约定

- 后端 Controller 原生保留 `/api/{domain}` 前缀；浏览器开发环境和生产网关原样转发该前缀，不移除或重复添加。
- 除登录、注册、验证码等公开入口外，请求使用 `Authorization: Bearer <accessToken>`。
- 普通 JSON 接口通常返回 `Result<T>`；流式接口按 OpenAPI 标注返回 SSE 或二进制内容。
- `requestBody` 与响应栏保留 OpenAPI schema 名称，具体字段见“组件模型”。

## 租户统计边界

- `/api/governance/usage/**` 只返回当前租户数据。
- `/api/governance/platform/usage/**` 要求 `platform:usage:read`，并由 IAM 校验归属租户和当前租户均为默认租户 ID 1、有效 super 角色、非委派状态。
- 平台统计无客户端 allTenants 开关；拒绝访问返回权限错误。

## 接口清单

### Agent Definition

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/agent/agents` | Get Page | 登录态；细粒度权限见权限矩阵 | pageNo[query,可选]:integer/int32; pageSize[query,可选]:integer/int32; name[query,可选]:string; status[query,可选]:integer/int32 | 200=*/*:ResultPageDataAgentVO |
| POST | `/api/agent/agents` | Create | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:AgentRequest | 200=*/*:ResultAgentVO |
| GET | `/api/agent/agents/definitions` | List Agents | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListAgentDefinition |
| GET | `/api/agent/agents/definitions/{agentId}` | Get Agent | 登录态；细粒度权限见权限矩阵 | agentId[path,必填]:string | 200=*/*:ResultAgentDefinition |
| DELETE | `/api/agent/agents/definitions/{agentId}` | Delete Agent | 登录态；细粒度权限见权限矩阵 | agentId[path,必填]:string | 200=*/*:ResultVoid |
| GET | `/api/agent/agents/node-types` | Get Node Types | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListNodeTypeMetaVO |
| GET | `/api/agent/agents/node-types/detail` | Get Node Type | 登录态；细粒度权限见权限矩阵 | nodeType[query,必填]:string | 200=*/*:ResultNodeTypeMetaVO |
| GET | `/api/agent/agents/options` | List All Options | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListIdNameOptionVO |
| POST | `/api/agent/agents/register` | Register Agent | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:RegisterAgentRequest | 200=*/*:ResultMapStringObject |
| POST | `/api/agent/agents/status` | Update Status | 登录态；细粒度权限见权限矩阵 | id[query,必填]:integer/int64; status[query,必填]:integer/int32 | 200=*/*:ResultVoid |
| POST | `/api/agent/agents/version/switch` | Switch Version | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; version[query,必填]:string | 200=*/*:ResultVoid |
| GET | `/api/agent/agents/{id}` | Get by Id | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultAgentDetailVO |
| PUT | `/api/agent/agents/{id}` | Update | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:AgentRequest | 200=*/*:ResultAgentVO |
| DELETE | `/api/agent/agents/{id}` | Delete | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### Agent Version

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/agent/versions/activate` | Activate | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; versionId[query,必填]:integer/int64 | 200=*/*:ResultVoid |
| POST | `/api/agent/versions/archive` | Archive | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; versionId[query,必填]:integer/int64 | 200=*/*:ResultVoid |
| POST | `/api/agent/versions/copy` | Copy | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; body[必填]=application/json:VersionRequest | 200=*/*:ResultAgentVersionVO |
| GET | `/api/agent/versions/graph/canvas` | Get Canvas | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; versionId[query,必填]:integer/int64 | 200=*/*:ResultString |
| POST | `/api/agent/versions/graph/canvas-update` | Update Canvas | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; versionId[query,必填]:integer/int64; body[必填]=application/json:string | 200=*/*:ResultVoid |
| GET | `/api/agent/versions/graph/detail` | Get Graph | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; versionId[query,必填]:integer/int64 | 200=*/*:ResultAgentVersionDetailVO |
| POST | `/api/agent/versions/graph/edge/create` | Add Edge | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; versionId[query,必填]:integer/int64; body[必填]=application/json:EdgeRequest | 200=*/*:ResultVoid |
| POST | `/api/agent/versions/graph/edge/delete` | Delete Edge | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; versionId[query,必填]:integer/int64; sourceNodeId[query,必填]:string; targetNodeId[query,必填]:string | 200=*/*:ResultVoid |
| POST | `/api/agent/versions/graph/node/create` | Add Node | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; versionId[query,必填]:integer/int64; body[必填]=application/json:NodeConfigRequest | 200=*/*:ResultVoid |
| POST | `/api/agent/versions/graph/node/delete` | Delete Node | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; versionId[query,必填]:integer/int64; nodeId[query,必填]:string | 200=*/*:ResultVoid |
| POST | `/api/agent/versions/graph/node/update` | Update Node | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; versionId[query,必填]:integer/int64; nodeId[query,必填]:string; body[必填]=application/json:NodeConfigRequest | 200=*/*:ResultVoid |
| POST | `/api/agent/versions/graph/update` | Update Graph | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; versionId[query,必填]:integer/int64; body[必填]=application/json:GraphConfigRequest | 200=*/*:ResultAgentVersionDetailVO |
| POST | `/api/agent/versions/graph/validate` | Validate Graph | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; versionId[query,必填]:integer/int64; body[必填]=application/json:GraphConfigRequest | 200=*/*:ResultGraphValidationVO |
| POST | `/api/agent/versions/publish` | Publish | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; versionId[query,必填]:integer/int64 | 200=*/*:ResultVoid |

### Agent Version CRUD

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/agent/agents/{agentId}/versions` | List Agent Versions | 登录态；细粒度权限见权限矩阵 | agentId[path,必填]:string | 200=*/*:ResultListAgentVersionVO |
| POST | `/api/agent/agents/{agentId}/versions` | Create Agent Version | 登录态；细粒度权限见权限矩阵 | agentId[path,必填]:string; body[必填]=application/json:VersionRequest | 200=*/*:ResultAgentVersionVO |
| GET | `/api/agent/agents/{agentId}/versions/{versionId}` | Get Agent Version | 登录态；细粒度权限见权限矩阵 | agentId[path,必填]:string; versionId[path,必填]:integer/int64 | 200=*/*:ResultAgentVersionDetailVO |
| PUT | `/api/agent/agents/{agentId}/versions/{versionId}` | Update Agent Version | 登录态；细粒度权限见权限矩阵 | agentId[path,必填]:string; versionId[path,必填]:integer/int64; body[必填]=application/json:VersionRequest | 200=*/*:ResultAgentVersionVO |
| DELETE | `/api/agent/agents/{agentId}/versions/{versionId}` | Delete Agent Version | 登录态；细粒度权限见权限矩阵 | agentId[path,必填]:string; versionId[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### Ai Model

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/model/model-configurations` | Get Page | 登录态；细粒度权限见权限矩阵 | platformId[query,可选]:integer/int64; pageNo[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataAiModelVO |
| POST | `/api/model/model-configurations` | Create | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:AiModelRequest | 200=*/*:ResultAiModelVO |
| POST | `/api/model/model-configurations/batch-delete` | Delete Batch | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:array<integer/int64> | 200=*/*:ResultVoid |
| GET | `/api/model/model-configurations/options` | Get Options | 登录态；细粒度权限见权限矩阵 | platformId[query,可选]:integer/int64 | 200=*/*:ResultListIdNameOptionVO |
| GET | `/api/model/model-configurations/platform` | Get by Platform Id | 登录态；细粒度权限见权限矩阵 | platformId[query,必填]:integer/int64 | 200=*/*:ResultListAiModelVO |
| GET | `/api/model/model-configurations/platform/by-code` | Get by Platform Code | 登录态；细粒度权限见权限矩阵 | platformCode[query,必填]:string | 200=*/*:ResultListAiModelResponse |
| GET | `/api/model/model-configurations/platform/default` | Get Default By Platform Id | 登录态；细粒度权限见权限矩阵 | platformId[query,必填]:integer/int64 | 200=*/*:ResultAiModelVO |
| POST | `/api/model/model-configurations/set-default` | Set Default | 登录态；细粒度权限见权限矩阵 | id[query,必填]:integer/int64 | 200=*/*:ResultAiModelVO |
| GET | `/api/model/model-configurations/{id}` | Get by Id | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultAiModelVO |
| PUT | `/api/model/model-configurations/{id}` | Update | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:AiModelRequest | 200=*/*:ResultAiModelVO |
| DELETE | `/api/model/model-configurations/{id}` | Delete | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### Ai Platform

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/model/platforms` | Get Page | 登录态；细粒度权限见权限矩阵 | name[query,可选]:string; code[query,可选]:string; pageNo[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataAiPlatformVO |
| POST | `/api/model/platforms` | Create | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:AiPlatformRequest | 200=*/*:ResultAiPlatformVO |
| GET | `/api/model/platforms/code` | Get by Code | 登录态；细粒度权限见权限矩阵 | code[query,必填]:string | 200=*/*:ResultAiPlatformResponse |
| GET | `/api/model/platforms/default` | Get Default | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultAiPlatformResponse |
| GET | `/api/model/platforms/enabled` | Get All Enabled | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListAiPlatformVO |
| GET | `/api/model/platforms/options` | Get Options | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListIdNameOptionVO |
| POST | `/api/model/platforms/reload` | Reload | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultVoid |
| POST | `/api/model/platforms/set-default` | Set Default | 登录态；细粒度权限见权限矩阵 | id[query,必填]:integer/int64 | 200=*/*:ResultAiPlatformVO |
| GET | `/api/model/platforms/{id}` | Get by Id | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultAiPlatformResponse |
| PUT | `/api/model/platforms/{id}` | Update | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:AiPlatformRequest | 200=*/*:ResultAiPlatformVO |
| DELETE | `/api/model/platforms/{id}` | Delete | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### Auth

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/iam/auth/code-login` | Code Login | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:CodeLoginRequest | 200=*/*:ResultLoginResponseVO |
| GET | `/api/iam/auth/codes` | Get Auth Codes | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListString |
| POST | `/api/iam/auth/current-role` | Switch Current Role | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:SwitchRoleRequest | 200=*/*:ResultSwitchContextResponse |
| POST | `/api/iam/auth/forget-password` | Forget Password | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:ForgetPasswordRequest | 200=*/*:ResultBoolean |
| POST | `/api/iam/auth/login` | Login | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:LoginRequest | 200=*/*:ResultLoginResponseVO |
| POST | `/api/iam/auth/logout` | Logout | 登录态；细粒度权限见权限矩阵 | Authorization[header,可选]:string | 200=*/*:ResultString |
| POST | `/api/iam/auth/refresh` | Refresh Token | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:RefreshTokenRequest | 200=*/*:ResultString |
| POST | `/api/iam/auth/register` | Register | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:LoginRequest | 200=*/*:ResultLoginResponseVO |
| POST | `/api/iam/auth/send-verification-code` | Send Verification Code | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:SendVerificationCodeRequest | 200=*/*:ResultBoolean |
| POST | `/api/iam/auth/switch-tenant` | Switch Tenant | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:SwitchTenantRequest | 200=*/*:ResultSwitchContextResponse |
| GET | `/api/iam/auth/tenants` | Get User Tenants | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListTenantInfoVO |

### Auth Code

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/iam/auth-codes` | Page Auth Codes | 登录态；细粒度权限见权限矩阵 | request[query,必填]:AuthCodePageRequest | 200=*/*:ResultPageDataAuthCodeOptionVO |
| POST | `/api/iam/auth-codes` | Create Auth Code | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:AuthCodeRequest | 200=*/*:ResultAuthCodeResponse |
| GET | `/api/iam/auth-codes/options` | Auth code options | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListAuthCodeOptionVO |
| POST | `/api/iam/auth-codes/roles/grant` | Grant role auth codes | 登录态；细粒度权限见权限矩阵 | roleId[query,必填]:integer/int64; tenantId[query,必填]:integer/int64; body[必填]=application/json:array<integer/int64> | 200=*/*:ResultVoid |
| GET | `/api/iam/auth-codes/roles/list` | List role auth codes | 登录态；细粒度权限见权限矩阵 | roleId[query,必填]:integer/int64; tenantId[query,必填]:integer/int64 | 200=*/*:ResultListString |
| POST | `/api/iam/auth-codes/roles/replace` | Replace role auth codes | 登录态；细粒度权限见权限矩阵 | roleId[query,必填]:integer/int64; tenantId[query,必填]:integer/int64; body[必填]=application/json:array<string> | 200=*/*:ResultVoid |
| POST | `/api/iam/auth-codes/roles/revoke` | Revoke role auth code | 登录态；细粒度权限见权限矩阵 | roleId[query,必填]:integer/int64; tenantId[query,必填]:integer/int64; authCodeId[query,必填]:integer/int64 | 200=*/*:ResultVoid |
| PUT | `/api/iam/auth-codes/{id}` | Update Auth Code | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:AuthCodeRequest | 200=*/*:ResultVoid |
| DELETE | `/api/iam/auth-codes/{id}` | Delete Auth Code | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### Captcha

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/iam/auth/captcha` | Get Captcha | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultCaptchaVO |
| POST | `/api/iam/auth/captcha/validate` | Validate Captcha | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:ValidateCaptchaRequest | 200=*/*:ResultValidateCaptchaResponse |

### Chat Product Assets

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/conversation/chat-products/characters` | characters | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListCharacterAsset |
| POST | `/api/conversation/chat-products/characters` | createCharacter | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:CharacterRequest | 200=*/*:ResultCharacterAsset |
| POST | `/api/conversation/chat-products/characters/import` | importCharacter | 登录态；细粒度权限见权限矩阵 | previewToken[query,必填]:string; body[可选]=multipart/form-data:object | 200=*/*:ResultCharacterAsset |
| POST | `/api/conversation/chat-products/characters/import/preview` | previewCharacterImport | 登录态；细粒度权限见权限矩阵 | body[可选]=multipart/form-data:object | 200=*/*:ResultPreview |
| GET | `/api/conversation/chat-products/characters/{id}` | character | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultCharacterAsset |
| DELETE | `/api/conversation/chat-products/characters/{id}` | deleteCharacter | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultVoid |
| GET | `/api/conversation/chat-products/characters/{id}/png` | exportCharacter | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=image/png:string/byte |
| GET | `/api/conversation/chat-products/groups` | groups | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListGroupChatAsset |
| POST | `/api/conversation/chat-products/groups` | createGroup | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:GroupRequest | 200=*/*:ResultGroupChatAsset |
| GET | `/api/conversation/chat-products/groups/{id}` | group | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultGroupChatAsset |
| DELETE | `/api/conversation/chat-products/groups/{id}` | deleteGroup | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultVoid |
| POST | `/api/conversation/chat-products/groups/{id}/next-speaker` | nextSpeaker | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; body[可选]=application/json:TurnRequest | 200=*/*:ResultTurnDecision |
| POST | `/api/conversation/chat-products/groups/{id}/turn` | runTurn | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; body[必填]=application/json:TurnRunRequest | 200=*/*:ResultGroupTurnRun |
| GET | `/api/conversation/chat-products/lorebooks` | lorebooks | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListLorebookAsset |
| POST | `/api/conversation/chat-products/lorebooks` | createLorebook | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:LorebookEntry | 200=*/*:ResultLorebookAsset |
| GET | `/api/conversation/chat-products/lorebooks/{id}` | lorebook | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultLorebookAsset |
| DELETE | `/api/conversation/chat-products/lorebooks/{id}` | deleteLorebook | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultVoid |
| GET | `/api/conversation/chat-products/personas` | personas | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListPersonaAsset |
| POST | `/api/conversation/chat-products/personas` | createPersona | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:Persona | 200=*/*:ResultPersonaAsset |
| GET | `/api/conversation/chat-products/personas/{id}` | persona | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultPersonaAsset |
| DELETE | `/api/conversation/chat-products/personas/{id}` | deletePersona | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultVoid |
| POST | `/api/conversation/chat-products/prompt-studio/preview` | preview_1 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:PromptPreviewRequest | 200=*/*:ResultPromptPreview |
| GET | `/api/conversation/chat-products/prompt-studio/templates` | prompts | 登录态；细粒度权限见权限矩阵 | templateId[query,可选]:string | 200=*/*:ResultListPromptTemplateVersion |
| POST | `/api/conversation/chat-products/prompt-studio/templates` | createPrompt | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:PromptRequest | 200=*/*:ResultPromptTemplateVersion |
| POST | `/api/conversation/chat-products/prompt-studio/templates/{templateId}/diff` | diffPrompt | 登录态；细粒度权限见权限矩阵 | templateId[path,必填]:string; body[必填]=application/json:DiffRequest | 200=*/*:ResultPromptDiff |
| POST | `/api/conversation/chat-products/prompt-studio/templates/{templateId}/publish` | publishPrompt | 登录态；细粒度权限见权限矩阵 | templateId[path,必填]:string; body[必填]=application/json:PublishRequest | 200=*/*:ResultPromptTemplateVersion |
| POST | `/api/conversation/chat-products/prompt-studio/templates/{templateId}/test` | testPrompt | 登录态；细粒度权限见权限矩阵 | templateId[path,必填]:string; body[必填]=application/json:PromptTestRequest | 200=*/*:ResultPromptTestRun |

### Conversation Platform

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/conversation/conversations` | list_11 | 登录态；细粒度权限见权限矩阵 | limit[query,可选]:integer/int32; offset[query,可选]:integer/int32 | 200=*/*:ResultListConversation |
| POST | `/api/conversation/conversations` | create_19 | 登录态；细粒度权限见权限矩阵 | Idempotency-Key[header,可选]:string; body[必填]=application/json:CreateConversationRequest | 200=*/*:ResultConversation |
| POST | `/api/conversation/conversations/import` | importConversation | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:ImportRequest/text/plain:ImportRequest | 200=*/*:ResultConversation |
| POST | `/api/conversation/conversations/import/preview` | importPreview | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:ImportRequest | 200=*/*:ResultPreview |
| GET | `/api/conversation/conversations/{id}` | detail_1 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultConversation |
| DELETE | `/api/conversation/conversations/{id}` | delete_18 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultVoid |
| PATCH | `/api/conversation/conversations/{id}` | update_18 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; body[必填]=application/json:UpdateConversationRequest | 200=*/*:ResultConversation |
| POST | `/api/conversation/conversations/{id}/active-leaf` | activeLeaf | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; messageId[query,可选]:string; body[可选]=application/json:ActiveLeafRequest | 200=*/*:ResultVoid |
| GET | `/api/conversation/conversations/{id}/branches` | branches | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultListConversation |
| POST | `/api/conversation/conversations/{id}/branches` | branch | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; messageId[query,必填]:string | 200=*/*:ResultConversation |
| GET | `/api/conversation/conversations/{id}/export` | export | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; format[query,可选]:string | 200=application/json:object |
| POST | `/api/conversation/conversations/{id}/generations` | generation | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; Idempotency-Key[header,可选]:string; body[必填]=application/json:MessageRequest | 200=*/*:ResultGenerationRun |
| GET | `/api/conversation/conversations/{id}/messages` | messages | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; limit[query,可选]:integer/int32 | 200=*/*:ResultListConversationMessage |
| POST | `/api/conversation/conversations/{id}/messages` | message | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; Idempotency-Key[header,可选]:string; body[必填]=application/json:MessageRequest | 200=*/*:ResultGenerationRun |
| GET | `/api/conversation/conversations/{id}/prompt-preview` | promptPreview | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultPromptPreview |

### Dict

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/iam/dicts` | Get Dict List | 登录态；细粒度权限见权限矩阵 | request[query,必填]:DictPageRequest | 200=*/*:ResultPageDataDictVO |
| POST | `/api/iam/dicts` | Create Dict | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:DictRequest | 200=*/*:ResultDictVO |
| POST | `/api/iam/dicts/batch-delete` | Delete Dicts | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:array<integer/int64> | 200=*/*:ResultVoid |
| GET | `/api/iam/dicts/type` | Get Dict By Type | 登录态；细粒度权限见权限矩阵 | dictType[query,必填]:string | 200=*/*:ResultListDictVO |
| PUT | `/api/iam/dicts/{id}` | Update Dict | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:DictRequest | 200=*/*:ResultDictVO |
| DELETE | `/api/iam/dicts/{id}` | Delete Dict | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### Execution

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/agent/executions/cancel` | Cancel Execution | 登录态；细粒度权限见权限矩阵 | executionId[query,必填]:string | 200=*/*:ResultVoid |
| GET | `/api/agent/executions/detail` | Get Execution Details | 登录态；细粒度权限见权限矩阵 | executionId[query,必填]:string | 200=*/*:ResultMapStringObject |
| POST | `/api/agent/executions/execute` | Execute Agent | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; body[可选]=application/json:object | 200=*/*:ResultMapStringObject |
| POST | `/api/agent/executions/execute-stream` | Execute Agent Stream | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; body[可选]=application/json:object | 200=text/event-stream:array<ResultMapStringObject> |
| GET | `/api/agent/executions/history` | Get Execution History | 登录态；细粒度权限见权限矩阵 | agentId[query,必填]:string; limit[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |
| POST | `/api/agent/executions/pause` | Pause Execution | 登录态；细粒度权限见权限矩阵 | executionId[query,必填]:string | 200=*/*:ResultVoid |
| POST | `/api/agent/executions/resume` | Resume Execution | 登录态；细粒度权限见权限矩阵 | executionId[query,必填]:string | 200=*/*:ResultMapStringObject |
| GET | `/api/agent/executions/status` | Get Execution Status | 登录态；细粒度权限见权限矩阵 | executionId[query,必填]:string | 200=*/*:ResultMapStringObject |

### File

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/iam/files` | 获取文件列表 | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListFileView |
| DELETE | `/api/iam/files` | 删除文件 | 登录态；细粒度权限见权限矩阵 | key[query,必填]:string | 200=*/*:ResultBoolean |
| GET | `/api/iam/files/config` | 获取文件存储配置 | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultMapStringObject |
| GET | `/api/iam/files/download` | 下载文件 | 登录态；细粒度权限见权限矩阵 | key[query,必填]:string | 200=*/*:string/binary |
| POST | `/api/iam/files/upload` | 上传文件 | 登录态；细粒度权限见权限矩阵 | body[可选]=application/json:object | 200=*/*:ResultFileView |

### MAGMA Memory Platform

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/memory/admin/indexes/rebuild` | rebuild | 登录态；细粒度权限见权限矩阵 | namespace[query,必填]:string | 200=*/*:ResultVoid |
| POST | `/api/memory/events` | ingest | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:EventRequest | 200=*/*:ResultMemoryEvent |
| POST | `/api/memory/events/{id}/confirm` | confirm | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultVoid |
| GET | `/api/memory/events/{id}/relations` | relations | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; graphType[query,必填]:string(TEMPORAL,SEMANTIC,CAUSAL,ENTITY); limit[query,可选]:integer/int32 | 200=*/*:ResultListMemoryEdge |
| POST | `/api/memory/events/{id}/revoke` | revoke | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultVoid |
| POST | `/api/memory/events/{id}/supersede` | supersede | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; body[必填]=application/json:EventRequest | 200=*/*:ResultMemoryEvent |
| POST | `/api/memory/query` | query | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:QueryRequest | 200=*/*:ResultMemoryRetrievalResult |
| GET | `/api/memory/retrieval-traces/{traceId}` | trace | 登录态；细粒度权限见权限矩阵 | traceId[path,必填]:string | 200=*/*:ResultMemoryRetrievalTrace |

### MCP 工具市场

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/tooling/tools/mcp/categories` | 获取工具分类 | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultSetString |
| GET | `/api/tooling/tools/mcp/stats` | 获取工具统计 | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultMapStringObject |
| GET | `/api/tooling/tools/mcp/tools` | 列出所有工具 | 登录态；细粒度权限见权限矩阵 | category[query,可选]:string; tag[query,可选]:string; keyword[query,可选]:string | 200=*/*:ResultListMcpToolDescriptor |
| GET | `/api/tooling/tools/mcp/tools/detail` | 获取工具详情 | 登录态；细粒度权限见权限矩阵 | name[query,必填]:string | 200=*/*:ResultMcpToolDescriptor |
| POST | `/api/tooling/tools/mcp/tools/execute` | 执行工具 | 登录态；细粒度权限见权限矩阵 | name[query,必填]:string; body[可选]=application/json:object | 200=*/*:ResultObject |

### Menu

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/iam/menus` | Get System Menu Page | 登录态；细粒度权限见权限矩阵 | request[query,必填]:MenuPageRequest | 200=*/*:ResultPageDataMenuVO |
| POST | `/api/iam/menus` | Create Menu | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:MenuRequest | 200=*/*:ResultVoid |
| GET | `/api/iam/menus/all` | Get All Menus | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListRouteMenuVO |
| GET | `/api/iam/menus/children` | Get Menu Children | 登录态；细粒度权限见权限矩阵 | parentId[query,必填]:integer/int64 | 200=*/*:ResultListRouteMenuVO |
| GET | `/api/iam/menus/list` | Get System Menu List | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListMenuVO |
| GET | `/api/iam/menus/name-exists` | Is Menu Name Exists | 登录态；细粒度权限见权限矩阵 | name[query,必填]:string; id[query,可选]:integer/int64 | 200=*/*:ResultBoolean |
| GET | `/api/iam/menus/path-exists` | Is Menu Path Exists | 登录态；细粒度权限见权限矩阵 | path[query,必填]:string; id[query,可选]:integer/int64 | 200=*/*:ResultBoolean |
| GET | `/api/iam/menus/permissions` | Get Menu Permissions Tree | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListRouteMenuVO |
| GET | `/api/iam/menus/roots` | Get Menu Roots | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListRouteMenuVO |
| GET | `/api/iam/menus/tree` | Get All Tree | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListRouteMenuVO |
| PUT | `/api/iam/menus/{id}` | Update Menu | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:MenuRequest | 200=*/*:ResultVoid |
| DELETE | `/api/iam/menus/{id}` | Delete Menu | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### Platform Usage

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/governance/platform/usage/by-model` | 平台按模型用量 | 登录态；细粒度权限见权限矩阵 | days[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |
| GET | `/api/governance/platform/usage/daily` | 平台按日用量 | 登录态；细粒度权限见权限矩阵 | days[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |
| GET | `/api/governance/platform/usage/embedding/overview` | 平台 Embedding 用量概览 | 登录态；细粒度权限见权限矩阵 | days[query,可选]:integer/int32 | 200=*/*:ResultMapStringObject |
| GET | `/api/governance/platform/usage/llm/daily` | 平台 LLM 按日用量 | 登录态；细粒度权限见权限矩阵 | days[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |
| GET | `/api/governance/platform/usage/llm/monthly` | 平台 LLM 按月用量 | 登录态；细粒度权限见权限矩阵 | months[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |
| GET | `/api/governance/platform/usage/llm/weekly` | 平台 LLM 按周用量 | 登录态；细粒度权限见权限矩阵 | weeks[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |
| GET | `/api/governance/platform/usage/monthly` | 平台按月用量 | 登录态；细粒度权限见权限矩阵 | months[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |
| GET | `/api/governance/platform/usage/overview` | 平台用量概览 | 登录态；细粒度权限见权限矩阵 | days[query,可选]:integer/int32 | 200=*/*:ResultMapStringObject |
| GET | `/api/governance/platform/usage/weekly` | 平台按周用量 | 登录态；细粒度权限见权限矩阵 | weeks[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |

### Usage

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/governance/usage/by-model` | LLM 按模型聚合 | 登录态；细粒度权限见权限矩阵 | days[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |
| GET | `/api/governance/usage/daily` | 按日聚合（所有类型，按 usage_type 分组） | 登录态；细粒度权限见权限矩阵 | days[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |
| GET | `/api/governance/usage/embedding/overview` | Embedding 用量概览 | 登录态；细粒度权限见权限矩阵 | days[query,可选]:integer/int32 | 200=*/*:ResultMapStringObject |
| GET | `/api/governance/usage/llm/daily` | LLM 按日聚合（含 token/cost） | 登录态；细粒度权限见权限矩阵 | days[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |
| GET | `/api/governance/usage/llm/monthly` | LLM 按月聚合（含 token/cost） | 登录态；细粒度权限见权限矩阵 | months[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |
| GET | `/api/governance/usage/llm/weekly` | LLM 按周聚合（含 token/cost） | 登录态；细粒度权限见权限矩阵 | weeks[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |
| GET | `/api/governance/usage/monthly` | 按月聚合（所有类型，按 usage_type 分组） | 登录态；细粒度权限见权限矩阵 | months[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |
| GET | `/api/governance/usage/overview` | 用量概览（所有类型） | 登录态；细粒度权限见权限矩阵 | days[query,可选]:integer/int32 | 200=*/*:ResultMapStringObject |
| GET | `/api/governance/usage/weekly` | 按周聚合（所有类型，按 usage_type 分组） | 登录态；细粒度权限见权限矩阵 | weeks[query,可选]:integer/int32 | 200=*/*:ResultListMapStringObject |

### agent-conversation-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/conversation/conversations/{conversationId}/agent-executions` | execute | 登录态；细粒度权限见权限矩阵 | conversationId[path,必填]:string; body[必填]=application/json:Request | 200=text/event-stream:array<ServerSentEventMapStringObject> |

### ai-app-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/agent/apps` | apps | 登录态；细粒度权限见权限矩阵 | limit[query,可选]:integer/int32 | 200=*/*:ResultListAiApp |
| POST | `/api/agent/apps` | createApp | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:AppRequest | 200=*/*:ResultAiApp |
| POST | `/api/agent/apps/{id}/execute` | executeApp | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; body[必填]=application/json:AppExecutionRequest | 200=*/*:ResultMapStringObject |
| POST | `/api/agent/apps/{id}/preview` | preview_2 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; body[必填]=application/json:PreviewRequest | 200=*/*:ResultAiAppPreview |
| GET | `/api/agent/apps/{id}/versions` | versions | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultListAiAppVersion |
| POST | `/api/agent/apps/{id}/versions` | version | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; body[必填]=application/json:VersionRequest | 200=*/*:ResultAiAppVersion |
| POST | `/api/agent/apps/{id}/versions/{versionId}/archive` | archive_2 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; versionId[path,必填]:string | 200=*/*:ResultAiAppVersion |
| POST | `/api/agent/apps/{id}/versions/{versionId}/publish` | publish_5 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; versionId[path,必填]:string | 200=*/*:ResultAiAppVersion |

### ai-runtime-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/agent/generations/{generationId}/runtime-events` | generationEvents | 登录态；细粒度权限见权限矩阵 | generationId[path,必填]:string; afterSeq[query,可选]:integer/int64; follow[query,可选]:boolean; waitMs[query,可选]:integer/int32; Last-Event-ID[header,可选]:string | 200=text/event-stream:array<ServerSentEventAiRunEvent> |
| GET | `/api/agent/runs` | runs | 登录态；细粒度权限见权限矩阵 | limit[query,可选]:integer/int32 | 200=*/*:ResultListAiRun |
| POST | `/api/agent/runs` | startRun | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:RunRequest | 200=*/*:ResultAiRun |
| GET | `/api/agent/runs/{id}` | run_2 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultAiRun |
| POST | `/api/agent/runs/{id}/cancel` | cancel_2 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultAiRun |
| GET | `/api/agent/runs/{id}/event-history` | eventHistory | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; afterSeq[query,可选]:integer/int64; limit[query,可选]:integer/int32 | 200=application/json:ResultListAiRunEvent |
| GET | `/api/agent/runs/{id}/events` | events | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; afterSeq[query,可选]:integer/int64; limit[query,可选]:integer/int32; follow[query,可选]:boolean; waitMs[query,可选]:integer/int32; Last-Event-ID[header,可选]:string | 200=text/event-stream:array<ServerSentEventAiRunEvent> |
| GET | `/api/agent/runs/{id}/prompt-snapshot` | promptSnapshot | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultMapStringObject |
| GET | `/api/agent/runs/{id}/trajectory` | trajectory | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultListAiRunEvent |

### analytics-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/analytics/ability-radar` | getAbilityRadar | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64; knowledgeId[query,必填]:integer/int64 | 200=*/*:ResultAbilityRadarResponse |
| GET | `/api/education/analytics/overview` | getOverview_1 | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64 | 200=*/*:ResultOverviewResponse |
| POST | `/api/education/analytics/record-create` | createRecord | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:StudyRecordRequest | 200=*/*:ResultStudyRecordResponse |
| GET | `/api/education/analytics/records` | listRecordsByStudent | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64 | 200=*/*:ResultListStudyRecordResponse |
| GET | `/api/education/analytics/records/knowledge` | listRecordsByStudentAndKnowledge | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64; knowledgeId[query,必填]:integer/int64 | 200=*/*:ResultListStudyRecordResponse |
| GET | `/api/education/analytics/trend` | getTrend | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64 | 200=*/*:ResultTrendResponse |
| GET | `/api/education/analytics/weak-points` | getWeakPoints | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64 | 200=*/*:ResultListWeakPointResponse |

### chapter-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/education/chapter` | create_17 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:ChapterRequest | 200=*/*:ResultChapterResponse |
| GET | `/api/education/chapter/children` | listByParentId | 登录态；细粒度权限见权限矩阵 | parentId[query,必填]:integer/int64 | 200=*/*:ResultListChapterResponse |
| POST | `/api/education/chapter/knowledge/bind` | replaceKnowledgeIds | 登录态；细粒度权限见权限矩阵 | chapterId[query,必填]:integer/int64; body[必填]=application/json:array<integer/int64> | 200=*/*:ResultVoid |
| GET | `/api/education/chapter/knowledge/list` | listKnowledgeIds | 登录态；细粒度权限见权限矩阵 | chapterId[query,必填]:integer/int64 | 200=*/*:ResultListLong |
| GET | `/api/education/chapter/textbook` | listByTextbookId | 登录态；细粒度权限见权限矩阵 | textbookId[query,必填]:integer/int64 | 200=*/*:ResultListChapterResponse |
| GET | `/api/education/chapter/tree` | getChapterTree | 登录态；细粒度权限见权限矩阵 | textbookId[query,必填]:integer/int64 | 200=*/*:ResultListChapterResponse |
| GET | `/api/education/chapter/{id}` | getById_12 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultChapterResponse |
| PUT | `/api/education/chapter/{id}` | update_15 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:ChapterRequest | 200=*/*:ResultVoid |
| DELETE | `/api/education/chapter/{id}` | delete_15 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### config-console-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/console/api/config` | describe | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ConfigResponse |
| POST | `/console/api/config` | save | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:ConfigChangeSet | 200=*/*:ConfigApplyResult |
| POST | `/console/api/config/restore-last-applied` | restore | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:RestoreRequest | 200=*/*:ConfigApplyResult |
| POST | `/console/api/config/validate` | validate | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:ConfigChangeSet | 200=*/*:ValidationResponse |

### console-session-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/console/api/session` | status | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:SessionResponse |
| POST | `/console/api/session/exchange` | exchange | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:ExchangeRequest | 200=*/*:SessionResponse |
| POST | `/console/api/session/logout` | logout | 登录态；细粒度权限见权限矩阵 | - | 200=OK |

### course-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/course` | list_9 | 登录态；细粒度权限见权限矩阵 | pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataCourseResponse |
| POST | `/api/education/course` | create_16 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:CourseRequest | 200=*/*:ResultCourseResponse |
| GET | `/api/education/course/grade` | listByGrade | 登录态；细粒度权限见权限矩阵 | grade[query,必填]:integer/int32 | 200=*/*:ResultListCourseResponse |
| POST | `/api/education/course/learn` | startLearning | 登录态；细粒度权限见权限矩阵 | courseId[query,必填]:integer/int64; studentId[query,必填]:integer/int64 | 200=*/*:ResultCourseResponse |
| GET | `/api/education/course/subject` | listBySubjectCode_2 | 登录态；细粒度权限见权限矩阵 | subjectCode[query,必填]:string | 200=*/*:ResultListCourseResponse |
| GET | `/api/education/course/{id}` | getById_11 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultCourseResponse |
| PUT | `/api/education/course/{id}` | update_14 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:CourseRequest | 200=*/*:ResultVoid |
| DELETE | `/api/education/course/{id}` | delete_14 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### education-resource-content-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/education-resources/{fileName}` | open | 登录态；细粒度权限见权限矩阵 | fileName[path,必填]:string | 200=*/*:string/binary |

### evaluation-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/agent/evaluations/datasets` | create_21 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:DatasetRequest | 200=*/*:ResultEvalDataset |
| GET | `/api/agent/evaluations/datasets/{id}/cases` | cases | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultListEvalCase |
| POST | `/api/agent/evaluations/datasets/{id}/cases` | addCase | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; body[必填]=application/json:CaseRequest | 200=*/*:ResultEvalCase |
| POST | `/api/agent/evaluations/runs` | run_1 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:RunRequest | 200=*/*:ResultEvalRun |
| GET | `/api/agent/evaluations/runs/{id}` | detail_2 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultEvalRun |
| GET | `/api/agent/evaluations/runs/{id}/results` | results | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultListEvalResult |

### exam-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/exam` | list_8 | 登录态；细粒度权限见权限矩阵 | pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataExamResponse |
| POST | `/api/education/exam` | create_15 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:ExamRequest | 200=*/*:ResultExamResponse |
| GET | `/api/education/exam/subject` | listBySubjectCode_1 | 登录态；细粒度权限见权限矩阵 | subjectCode[query,必填]:string | 200=*/*:ResultListExamResponse |
| GET | `/api/education/exam/teacher` | listByTeacherId | 登录态；细粒度权限见权限矩阵 | teacherId[query,必填]:integer/int64 | 200=*/*:ResultListExamResponse |
| GET | `/api/education/exam/{id}` | getById_10 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultExamResponse |
| PUT | `/api/education/exam/{id}` | update_13 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:ExamRequest | 200=*/*:ResultVoid |
| DELETE | `/api/education/exam/{id}` | delete_13 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### exam-publishing-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| PUT | `/api/education/exam/{examId}/composition` | replaceComposition | 登录态；细粒度权限见权限矩阵 | examId[path,必填]:integer/int64; body[必填]=application/json:ExamCompositionRequest | 200=*/*:ResultVoid |
| POST | `/api/education/exam/{examId}/publish` | publish_2 | 登录态；细粒度权限见权限矩阵 | examId[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### exam-taking-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/exam/attempts/{attemptId}` | result | 登录态；细粒度权限见权限矩阵 | attemptId[path,必填]:integer/int64 | 200=*/*:ResultExamResultResponse |
| GET | `/api/education/exam/attempts/{attemptId}/draft` | draft | 登录态；细粒度权限见权限矩阵 | attemptId[path,必填]:integer/int64 | 200=*/*:ResultMapLongString |
| PUT | `/api/education/exam/attempts/{attemptId}/draft` | saveDraft | 登录态；细粒度权限见权限矩阵 | attemptId[path,必填]:integer/int64; body[必填]=application/json:ExamSubmissionAnswer | 200=*/*:ResultVoid |
| POST | `/api/education/exam/attempts/{attemptId}/submit` | submit_2 | 登录态；细粒度权限见权限矩阵 | attemptId[path,必填]:integer/int64; body[必填]=application/json:SubmitExamRequest | 200=*/*:ResultExamResultResponse |
| GET | `/api/education/exam/available` | available | 登录态；细粒度权限见权限矩阵 | subjectCode[query,可选]:string; pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataExamResponse |
| GET | `/api/education/exam/available-summary` | availableSummary | 登录态；细粒度权限见权限矩阵 | subjectCode[query,可选]:string; pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataExamSummaryResponse |
| GET | `/api/education/exam/history` | history | 登录态；细粒度权限见权限矩阵 | pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataExamSummaryResponse |
| POST | `/api/education/exam/{examId}/attempts` | start | 登录态；细粒度权限见权限矩阵 | examId[path,必填]:integer/int64 | 200=*/*:ResultExamPaperResponse |
| GET | `/api/education/exam/{examId}/paper` | paper | 登录态；细粒度权限见权限矩阵 | examId[path,必填]:integer/int64 | 200=*/*:ResultExamPaperResponse |

### generation-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/conversation/generations/{id}/cancel` | cancel_1 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultVoid |
| GET | `/api/conversation/generations/{id}/events` | stream | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; afterSeq[query,可选]:integer/int32; follow[query,可选]:boolean; waitMs[query,可选]:integer/int32; Last-Event-ID[header,可选]:string | 200=text/event-stream:GenerationEvent |

### intent-def-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/agent/intents` | page_5 | 登录态；细粒度权限见权限矩阵 | agentId[query,可选]:string; name[query,可选]:string; code[query,可选]:string; category[query,可选]:string; pageNo[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataIntentDefVO |
| POST | `/api/agent/intents` | create_20 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:IntentDefRequest | 200=*/*:ResultIntentDefVO |
| DELETE | `/api/agent/intents` | deleteBatch_1 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:array<integer/int64> | 200=*/*:ResultVoid |
| GET | `/api/agent/intents/options` | options_2 | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListIdNameOptionVO |
| GET | `/api/agent/intents/{id}` | detail | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultIntentDefVO |
| PUT | `/api/agent/intents/{id}` | update_16 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:IntentDefRequest | 200=*/*:ResultIntentDefVO |
| DELETE | `/api/agent/intents/{id}` | delete_16 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### message-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/conversation/messages/{messageId}/edits` | edit | 登录态；细粒度权限见权限矩阵 | messageId[path,必填]:string; Idempotency-Key[header,可选]:string; body[必填]=application/json:EditRequest | 200=*/*:ResultConversationMessage |
| POST | `/api/conversation/messages/{messageId}/generations` | retry_1 | 登录态；细粒度权限见权限矩阵 | messageId[path,必填]:string; Idempotency-Key[header,可选]:string; body[可选]=application/json:RetryRequest | 200=*/*:ResultGenerationRun |

### model-gateway-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/model/providers` | models | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListModelProviderCapabilities |
| GET | `/api/model/providers/{id}/health` | healthById | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultProviderHealth |
| GET | `/api/model/providers/{provider}/{model}/health` | health | 登录态；细粒度权限见权限矩阵 | provider[path,必填]:string; model[path,必填]:string | 200=*/*:ResultProviderHealth |
| GET | `/api/model/routes` | routes | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListModelRoutePolicy |
| POST | `/api/model/routes` | save_1 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:RouteRequest | 200=*/*:ResultModelRoutePolicy |
| POST | `/api/model/routes/{id}/test` | test | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; body[可选]=application/json:TestRequest | 200=*/*:ResultModelProviderCapabilities |

### open-ai-compatible-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/conversation/chat/completions` | chatCompletions | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:ChatCompletionRequest | 200=application/json:object/text/event-stream:object |
| POST | `/api/conversation/responses` | responses | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:ResponsesRequest | 200=application/json:object/text/event-stream:object |
| GET | `/api/model/models` | models_1 | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:object |

### prompt-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/conversation/prompts` | list_10 | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListPromptTemplate |
| POST | `/api/conversation/prompts` | create_18 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:CreateRequest | 200=*/*:ResultPromptTemplate |
| POST | `/api/conversation/prompts/preview` | preview | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:PreviewRequest | 200=*/*:ResultPromptPreview |
| POST | `/api/conversation/prompts/{id}/publish` | publish_3 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultPromptTemplate |

### question-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/question` | list_7 | 登录态；细粒度权限见权限矩阵 | pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataQuestionResponse |
| POST | `/api/education/question` | create_14 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:QuestionRequest | 200=*/*:ResultQuestionResponse |
| GET | `/api/education/question/difficulty` | listByDifficulty | 登录态；细粒度权限见权限矩阵 | difficulty[query,必填]:integer/int32 | 200=*/*:ResultListQuestionResponse |
| GET | `/api/education/question/subject-grade` | listBySubjectAndGrade_1 | 登录态；细粒度权限见权限矩阵 | subjectCode[query,必填]:string; grade[query,可选]:integer/int32 | 200=*/*:ResultListQuestionResponse |
| GET | `/api/education/question/type` | listByType_1 | 登录态；细粒度权限见权限矩阵 | type[query,必填]:string | 200=*/*:ResultListQuestionResponse |
| GET | `/api/education/question/{id}` | getById_9 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultQuestionResponse |
| PUT | `/api/education/question/{id}` | update_12 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:QuestionRequest | 200=*/*:ResultVoid |
| DELETE | `/api/education/question/{id}` | delete_12 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### resource-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/resource` | list_6 | 登录态；细粒度权限见权限矩阵 | pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataResourceResponse |
| POST | `/api/education/resource` | create_13 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:ResourceRequest | 200=*/*:ResultResourceResponse |
| GET | `/api/education/resource/subject` | listBySubjectCode | 登录态；细粒度权限见权限矩阵 | subjectCode[query,必填]:string | 200=*/*:ResultListResourceResponse |
| GET | `/api/education/resource/type` | listByType | 登录态；细粒度权限见权限矩阵 | type[query,必填]:string | 200=*/*:ResultListResourceResponse |
| GET | `/api/education/resource/{id}` | getById_8 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultResourceResponse |
| PUT | `/api/education/resource/{id}` | update_11 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:ResourceRequest | 200=*/*:ResultVoid |
| DELETE | `/api/education/resource/{id}` | delete_11 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### review-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/review` | list_5 | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64; status[query,必填]:integer/int32 | 200=*/*:ResultListReviewTaskResponse |
| POST | `/api/education/review` | create_12 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:ReviewRequest | 200=*/*:ResultReviewTaskResponse |
| POST | `/api/education/review/complete` | complete | 登录态；细粒度权限见权限矩阵 | id[query,必填]:integer/int64; body[必填]=application/json:CompleteReviewRequest | 200=*/*:ResultVoid |
| GET | `/api/education/review/today` | listTodayTasks | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64 | 200=*/*:ResultListReviewTaskResponse |
| GET | `/api/education/review/{id}` | getById_7 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultReviewTaskResponse |
| PUT | `/api/education/review/{id}` | update_10 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:ReviewRequest | 200=*/*:ResultVoid |
| DELETE | `/api/education/review/{id}` | delete_10 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### role-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/iam/roles` | getRoleList | 登录态；细粒度权限见权限矩阵 | r[query,必填]:RolePageRequest | 200=*/*:ResultPageDataRoleVO |
| POST | `/api/iam/roles` | createRole | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:RoleRequest | 200=*/*:ResultVoid |
| GET | `/api/iam/roles/all` | getAllRoles | 登录态；细粒度权限见权限矩阵 | status[query,可选]:string; tenantId[query,必填]:integer/int64 | 200=*/*:ResultListRoleVO |
| POST | `/api/iam/roles/menus/replace` | replaceRoleMenus | 登录态；细粒度权限见权限矩阵 | id[query,必填]:integer/int64; tenantId[query,必填]:integer/int64; body[必填]=application/json:array<integer/int64> | 200=*/*:ResultVoid |
| POST | `/api/iam/roles/users/add` | assignUserRoles | 登录态；细粒度权限见权限矩阵 | id[query,必填]:integer/int64; body[必填]=application/json:AssignUserRolesRequest | 200=*/*:ResultVoid |
| POST | `/api/iam/roles/users/remove` | removeUserRoles | 登录态；细粒度权限见权限矩阵 | id[query,必填]:integer/int64; body[必填]=application/json:AssignUserRolesRequest | 200=*/*:ResultVoid |
| GET | `/api/iam/roles/{id}` | getRoleDetail | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; tenantId[query,必填]:integer/int64 | 200=*/*:ResultRoleVO |
| PUT | `/api/iam/roles/{id}` | updateRole | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:RoleRequest | 200=*/*:ResultVoid |
| DELETE | `/api/iam/roles/{id}` | deleteRole | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### runtime-console-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/console/api/logs/files` | logFiles | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:LogFilesResponse |
| GET | `/console/api/logs/tail` | tail | 登录态；细粒度权限见权限矩阵 | file[query,必填]:string; cursor[query,可选]:string; maxBytes[query,可选]:integer/int32; level[query,可选]:string; query[query,可选]:string | 200=*/*:LogChunk |
| GET | `/console/api/metrics` | metrics | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:MetricsResponse |
| GET | `/console/api/runtime` | runtime | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:RuntimeStatus |

### runtime-lifecycle-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/console/api/lifecycle/internal-link` | internalLink | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:object |
| POST | `/console/api/lifecycle/internal-shutdown` | internalShutdown | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:object |
| POST | `/console/api/lifecycle/restart` | restart | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:object |
| POST | `/console/api/lifecycle/stop` | stop | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:object |

### student-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/students` | list_4 | 登录态；细粒度权限见权限矩阵 | pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataStudentResponse |
| POST | `/api/education/students` | create_11 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:StudentRequest | 200=*/*:ResultStudentResponse |
| GET | `/api/education/students/me` | getMe | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultStudentResponse |
| GET | `/api/education/students/user` | getByUserId | 登录态；细粒度权限见权限矩阵 | userId[query,必填]:integer/int64 | 200=*/*:ResultStudentResponse |
| GET | `/api/education/students/{id}` | getById_6 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultStudentResponse |
| PUT | `/api/education/students/{id}` | update_9 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:StudentRequest | 200=*/*:ResultVoid |
| DELETE | `/api/education/students/{id}` | delete_9 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### student-learning-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/student-learning/courses` | courses | 登录态；细粒度权限见权限矩阵 | subjectCode[query,可选]:string; grade[query,可选]:integer/int32; pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataCourseResponse |
| GET | `/api/education/student-learning/courses/{id}` | course | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultCourseDetailResponse |
| GET | `/api/education/student-learning/questions` | questions | 登录态；细粒度权限见权限矩阵 | subjectCode[query,必填]:string; grade[query,可选]:integer/int32 | 200=*/*:ResultListPracticeQuestionResponse |
| GET | `/api/education/student-learning/questions/{id}` | question | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultPracticeQuestionResponse |
| POST | `/api/education/student-learning/questions/{id}/check` | check | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:PracticeCheckRequest | 200=*/*:ResultPracticeCheckResponse |
| POST | `/api/education/student-learning/questions/{id}/submissions` | submit_1 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:PracticeSubmissionRequest | 200=*/*:ResultPracticeSubmissionResponse |
| GET | `/api/education/student-learning/wrong-questions` | wrongQuestions | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListWrongPracticeResponse |

### student-tutor-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/student-tutor/knowledge` | knowledge | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListKnowledgeResponse |
| POST | `/api/education/student-tutor/plan` | plan | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:StudentTutorRequest | 200=*/*:ResultStudentTutorResponse |
| POST | `/api/education/student-tutor/practice` | practice | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:StudentTutorRequest | 200=*/*:ResultStudentTutorResponse |
| POST | `/api/education/student-tutor/report` | report | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:StudentTutorRequest | 200=*/*:ResultStudentTutorResponse |
| POST | `/api/education/student-tutor/teach` | teach | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:StudentTutorRequest | 200=*/*:ResultStudentTutorResponse |

### study-plan-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/education/study-plan` | create_10 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:StudyPlanRequest | 200=*/*:ResultStudyPlanResponse |
| GET | `/api/education/study-plan/active` | listActiveByStudent | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64 | 200=*/*:ResultListStudyPlanResponse |
| GET | `/api/education/study-plan/student` | listByStudentId_1 | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64 | 200=*/*:ResultListStudyPlanResponse |
| GET | `/api/education/study-plan/today-tasks` | getTodayTasks | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64 | 200=*/*:ResultListDailyTaskResponse |
| GET | `/api/education/study-plan/{id}` | getById_5 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultStudyPlanResponse |
| PUT | `/api/education/study-plan/{id}` | update_8 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:StudyPlanRequest | 200=*/*:ResultVoid |
| DELETE | `/api/education/study-plan/{id}` | delete_8 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### subject-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/subject` | list_3 | 登录态；细粒度权限见权限矩阵 | pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataSubjectResponse |
| POST | `/api/education/subject` | create_9 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:SubjectRequest | 200=*/*:ResultSubjectResponse |
| GET | `/api/education/subject/code` | getByCode_1 | 登录态；细粒度权限见权限矩阵 | code[query,必填]:string | 200=*/*:ResultSubjectResponse |
| GET | `/api/education/subject/grade-level` | listByGradeLevel | 登录态；细粒度权限见权限矩阵 | gradeLevel[query,必填]:string | 200=*/*:ResultListSubjectResponse |
| GET | `/api/education/subject/{id}` | getById_4 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultSubjectResponse |
| PUT | `/api/education/subject/{id}` | update_7 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:SubjectRequest | 200=*/*:ResultVoid |
| DELETE | `/api/education/subject/{id}` | delete_7 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### tenant-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/iam/tenants` | getTenantPage | 登录态；细粒度权限见权限矩阵 | r[query,必填]:TenantPageRequest | 200=*/*:ResultPageDataTenantVO |
| POST | `/api/iam/tenants` | createTenant | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:TenantRequest | 200=*/*:ResultVoid |
| GET | `/api/iam/tenants/tree` | getAllTenants | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListTenantVO |
| GET | `/api/iam/tenants/{id}` | getTenantById | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultTenantVO |
| PUT | `/api/iam/tenants/{id}` | updateTenant | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:TenantRequest | 200=*/*:ResultVoid |
| DELETE | `/api/iam/tenants/{id}` | deleteTenant | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### textbook-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/textbook` | list_2 | 登录态；细粒度权限见权限矩阵 | pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32 | 200=*/*:ResultPageDataTextbookResponse |
| POST | `/api/education/textbook` | create_8 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:TextbookRequest | 200=*/*:ResultTextbookResponse |
| GET | `/api/education/textbook/subject-grade` | listBySubjectAndGrade | 登录态；细粒度权限见权限矩阵 | subjectCode[query,必填]:string; grade[query,必填]:integer/int32 | 200=*/*:ResultListTextbookResponse |
| GET | `/api/education/textbook/{id}` | getById_3 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultTextbookResponse |
| PUT | `/api/education/textbook/{id}` | update_6 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:TextbookRequest | 200=*/*:ResultVoid |
| DELETE | `/api/education/textbook/{id}` | delete_6 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### timezone-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/iam/timezone/current` | getTimezone | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultString |
| GET | `/api/iam/timezone/options` | getTimezoneOptions | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListTimezoneOptionVO |
| POST | `/api/iam/timezone/set` | setTimezone | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:SetTimezoneRequest | 200=*/*:ResultVoid |

### tool-approval-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/agent/approvals` | listAll | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListToolApproval |
| POST | `/api/agent/approvals/{id}/approve` | approve_1 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultToolApproval |
| POST | `/api/agent/approvals/{id}/approve-and-resume` | approveAndResume | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultToolApproval |
| POST | `/api/agent/approvals/{id}/confirm-completed` | confirmClaimedSuccess | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; body[必填]=application/json:ManualResolutionRequest | 200=*/*:ResultToolApproval |
| POST | `/api/agent/approvals/{id}/confirm-not-executed` | confirmClaimedNotExecuted | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string; body[必填]=application/json:ManualNonExecutionResolutionRequest | 200=*/*:ResultToolApproval |
| POST | `/api/agent/approvals/{id}/reject` | reject_1 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultToolApproval |
| POST | `/api/agent/approvals/{id}/reject-and-cancel` | rejectAndCancel | 登录态；细粒度权限见权限矩阵 | id[path,必填]:string | 200=*/*:ResultToolApproval |
| GET | `/api/agent/runs/{runId}/approvals` | list_12 | 登录态；细粒度权限见权限矩阵 | runId[path,必填]:string | 200=*/*:ResultListToolApproval |
| POST | `/api/agent/runs/{runId}/approvals` | request | 登录态；细粒度权限见权限矩阵 | runId[path,必填]:string; body[必填]=application/json:Request | 200=*/*:ResultToolApproval |

### user-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/iam/users` | getUserList | 登录态；细粒度权限见权限矩阵 | r[query,必填]:UserPageRequest | 200=*/*:ResultPageDataUserVO |
| POST | `/api/iam/users` | createUser | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:UserRequest | 200=*/*:ResultMapStringObject |
| GET | `/api/iam/users/detail` | getUserInfo | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultUserVO |
| POST | `/api/iam/users/password/change` | changePassword | 登录态；细粒度权限见权限矩阵 | userId[query,必填]:integer/int64; body[必填]=application/json:ChangePasswordRequest | 200=*/*:ResultVoid |
| POST | `/api/iam/users/password/reset` | resetPassword | 登录态；细粒度权限见权限矩阵 | userId[query,必填]:integer/int64; body[必填]=application/json:ResetPasswordRequest | 200=*/*:ResultMapStringString |
| GET | `/api/iam/users/tenant-assignments` | getTenantAssignments | 登录态；细粒度权限见权限矩阵 | userId[query,必填]:integer/int64 | 200=*/*:ResultListUserTenantAssignmentVO |
| POST | `/api/iam/users/tenant-assignments/replace` | replaceTenantAssignments | 登录态；细粒度权限见权限矩阵 | userId[query,必填]:integer/int64; body[必填]=application/json:array<UserTenantRoleRequest> | 200=*/*:ResultVoid |
| PUT | `/api/iam/users/{id}` | updateUser | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:UserRequest | 200=*/*:ResultVoid |
| DELETE | `/api/iam/users/{id}` | deleteUser | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### wrong-question-controller

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/education/wrong-question` | create_7 | 登录态；细粒度权限见权限矩阵 | body[必填]=application/json:WrongQuestionRequest | 200=*/*:ResultWrongQuestionResponse |
| GET | `/api/education/wrong-question/student` | listByStudentId | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64 | 200=*/*:ResultListWrongQuestionResponse |
| GET | `/api/education/wrong-question/{id}` | getById_2 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultWrongQuestionResponse |
| PUT | `/api/education/wrong-question/{id}` | update_5 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; body[必填]=application/json:WrongQuestionRequest | 200=*/*:ResultVoid |
| DELETE | `/api/education/wrong-question/{id}` | delete_5 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64 | 200=*/*:ResultVoid |

### 插件系统

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/tooling/plugins` | 列出所有插件 | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListPluginInfoVO |
| GET | `/api/tooling/plugins/market` | market | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListPluginMarketEntry |
| POST | `/api/tooling/plugins/market/publish` | publish | 登录态；细粒度权限见权限矩阵 | developmentMode[query,可选]:boolean; body[必填]=application/json:PluginMarketEntry | 200=*/*:ResultPluginMarketEntry |
| POST | `/api/tooling/plugins/market/{pluginId}/disable` | disable | 登录态；细粒度权限见权限矩阵 | pluginId[path,必填]:string | 200=*/*:ResultVoid |
| POST | `/api/tooling/plugins/scan` | 重新扫描插件目录 | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultVoid |
| POST | `/api/tooling/plugins/start` | 启动插件 | 登录态；细粒度权限见权限矩阵 | pluginId[query,必填]:string | 200=*/*:ResultVoid |
| POST | `/api/tooling/plugins/stop` | 停止插件 | 登录态；细粒度权限见权限矩阵 | pluginId[query,必填]:string | 200=*/*:ResultVoid |
| POST | `/api/tooling/plugins/uninstall` | 卸载插件 | 登录态；细粒度权限见权限矩阵 | pluginId[query,必填]:string | 200=*/*:ResultVoid |

### 智能推荐

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/education/recommend/hybrid` | 混合推荐 — 聚合知识点/题目/资源/复习 + AI 综合学习建议 | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64 | 200=*/*:ResultHybridRecommendResponse |
| GET | `/api/education/recommend/knowledge` | 推荐薄弱知识点 — 基于能力差距 + 遗忘紧迫度 | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64; topK[query,可选]:integer/int32 | 200=*/*:ResultListKnowledgeRecommendResponse |
| GET | `/api/education/recommend/questions` | 推荐题目 — 基于薄弱知识点 + 难度匹配 + 能力维度 | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64; count[query,可选]:integer/int32 | 200=*/*:ResultListQuestionRecommendResponse |
| GET | `/api/education/recommend/resources` | 推荐学习资源 — 基于薄弱点 + 最近学习知识点 | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64; topK[query,可选]:integer/int32 | 200=*/*:ResultListResourceRecommendResponse |
| GET | `/api/education/recommend/review` | 推荐复习任务 — 基于遗忘曲线的到期/即将到期复习 | 登录态；细粒度权限见权限矩阵 | studentId[query,必填]:integer/int64; count[query,可选]:integer/int32 | 200=*/*:ResultListQuestionRecommendResponse |

### 知识任务

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/knowledge/ingestion-jobs` | page_6 | 登录态；细粒度权限见权限矩阵 | pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32; spaceId[query,可选]:integer/int64; status[query,可选]:string; version[header,可选]:string | 200=*/*:ResultPageDataJobView |
| GET | `/api/knowledge/ingestion-jobs/{id}` | get_2 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultJobView |
| POST | `/api/knowledge/ingestion-jobs/{id}/cancel` | cancel | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultVoid |
| POST | `/api/knowledge/ingestion-jobs/{id}/retry` | retry | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultVoid |

### 知识关系

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/knowledge/points/{pointId}/relations` | list_1 | 登录态；细粒度权限见权限矩阵 | pointId[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultListRelationView |
| POST | `/api/knowledge/points/{pointId}/relations` | create_4 | 登录态；细粒度权限见权限矩阵 | pointId[path,必填]:integer/int64; version[header,可选]:string; body[必填]=application/json:RelationRequest | 200=*/*:ResultVoid |
| DELETE | `/api/knowledge/points/{pointId}/relations/{targetId}` | delete_21 | 登录态；细粒度权限见权限矩阵 | pointId[path,必填]:integer/int64; targetId[path,必填]:integer/int64; type[query,必填]:string(PRE,NEXT,INCLUDE,RELATED,SIMILAR,BELONG); version[header,可选]:string | 200=*/*:ResultVoid |

### 知识平台审计

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/knowledge/audits` | page_7 | 登录态；细粒度权限见权限矩阵 | pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32; spaceId[query,可选]:integer/int64; version[header,可选]:string | 200=*/*:ResultPageDataKnowledgeAuditResponse |

### 知识引擎运维

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/knowledge/system/backup` | backup | 登录态；细粒度权限见权限矩阵 | version[header,可选]:string | 200=*/*:ResultBackupResult |
| POST | `/api/knowledge/system/restore-check` | restoreCheck | 登录态；细粒度权限见权限矩阵 | fileName[query,必填]:string; version[header,可选]:string | 200=*/*:ResultRestoreCheckResult |
| GET | `/api/knowledge/system/status` | status_1 | 登录态；细粒度权限见权限矩阵 | version[header,可选]:string | 200=*/*:ResultMapStringObject |

### 知识文档

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/knowledge/documents/upload-sessions/{sessionId}` | uploadStatus | 登录态；细粒度权限见权限矩阵 | sessionId[path,必填]:string; version[header,可选]:string | 200=*/*:ResultUploadSession |
| DELETE | `/api/knowledge/documents/upload-sessions/{sessionId}` | cancelUpload | 登录态；细粒度权限见权限矩阵 | sessionId[path,必填]:string; version[header,可选]:string | 200=*/*:ResultVoid |
| POST | `/api/knowledge/documents/upload-sessions/{sessionId}/chunks/{index}` | uploadChunk | 登录态；细粒度权限见权限矩阵 | sessionId[path,必填]:string; index[path,必填]:integer/int32; totalChunks[query,必填]:integer/int32; version[header,可选]:string; body[可选]=multipart/form-data:object | 200=*/*:ResultUploadSession |
| POST | `/api/knowledge/documents/upload-sessions/{sessionId}/complete` | completeUpload | 登录态；细粒度权限见权限矩阵 | sessionId[path,必填]:string; version[header,可选]:string | 200=*/*:ResultUploadResult |
| GET | `/api/knowledge/documents/{id}` | get_3 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultDocumentView |
| DELETE | `/api/knowledge/documents/{id}` | delete_19 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultVoid |
| POST | `/api/knowledge/documents/{id}/approve` | approve | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; comment[query,可选]:string; version[header,可选]:string | 200=*/*:ResultDocumentView |
| POST | `/api/knowledge/documents/{id}/archive` | archive | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; comment[query,可选]:string; version[header,可选]:string | 200=*/*:ResultDocumentView |
| GET | `/api/knowledge/documents/{id}/preview` | preview_3 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:string/byte |
| POST | `/api/knowledge/documents/{id}/publish` | publish_1 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; comment[query,可选]:string; version[header,可选]:string | 200=*/*:ResultDocumentView |
| POST | `/api/knowledge/documents/{id}/reject` | reject | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; comment[query,可选]:string; version[header,可选]:string | 200=*/*:ResultDocumentView |
| POST | `/api/knowledge/documents/{id}/submit` | submit | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; comment[query,可选]:string; version[header,可选]:string | 200=*/*:ResultDocumentView |
| GET | `/api/knowledge/documents/{id}/versions` | versions_1 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultListVersionView |
| POST | `/api/knowledge/documents/{id}/versions/{versionId}/rollback` | rollback | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; versionId[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultDocumentView |
| GET | `/api/knowledge/spaces/{spaceId}/documents` | page_2 | 登录态；细粒度权限见权限矩阵 | spaceId[path,必填]:integer/int64; pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32; keyword[query,可选]:string; lifecycleStatus[query,可选]:string; parseStatus[query,可选]:string; version[header,可选]:string | 200=*/*:ResultPageDataDocumentView |
| POST | `/api/knowledge/spaces/{spaceId}/documents` | upload | 登录态；细粒度权限见权限矩阵 | spaceId[path,必填]:integer/int64; title[query,可选]:string; version[header,可选]:string; body[可选]=multipart/form-data:object | 200=*/*:ResultUploadResult |
| POST | `/api/knowledge/spaces/{spaceId}/documents/import-url` | importUrl | 登录态；细粒度权限见权限矩阵 | spaceId[path,必填]:integer/int64; version[header,可选]:string; body[必填]=application/json:ImportUrlRequest | 200=*/*:ResultUploadResult |
| POST | `/api/knowledge/spaces/{spaceId}/documents/upload-sessions` | beginUpload | 登录态；细粒度权限见权限矩阵 | spaceId[path,必填]:integer/int64; version[header,可选]:string; body[必填]=application/json:BeginRequest | 200=*/*:ResultUploadSession |

### 知识检索

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| POST | `/api/knowledge/index-jobs/rebuild` | rebuild_1 | 登录态；细粒度权限见权限矩阵 | version[header,可选]:string; body[必填]=application/json:RebuildRequest | 200=*/*:ResultLong |
| POST | `/api/knowledge/search` | search | 登录态；细粒度权限见权限矩阵 | version[header,可选]:string; body[必填]=application/json:SearchRequest | 200=*/*:ResultSearchResponse |

### 知识点

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/knowledge/points/{id}` | get_1 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultPointView |
| PUT | `/api/knowledge/points/{id}` | update_3 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string; body[必填]=application/json:UpdatePointRequest | 200=*/*:ResultPointView |
| DELETE | `/api/knowledge/points/{id}` | delete_3 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultVoid |
| GET | `/api/knowledge/points/{id}/graph` | graph | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultKnowledgeGraphResponse |
| GET | `/api/knowledge/spaces/{spaceId}/points` | page_1 | 登录态；细粒度权限见权限矩阵 | spaceId[path,必填]:integer/int64; pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32; keyword[query,可选]:string; category[query,可选]:string; version[header,可选]:string | 200=*/*:ResultPageDataPointView |
| POST | `/api/knowledge/spaces/{spaceId}/points` | create_3 | 登录态；细粒度权限见权限矩阵 | spaceId[path,必填]:integer/int64; version[header,可选]:string; body[必填]=application/json:CreatePointRequest | 200=*/*:ResultPointView |

### 知识点文档关系

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/knowledge/documents/{documentId}/points` | listPoints | 登录态；细粒度权限见权限矩阵 | documentId[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultListLong |
| PUT | `/api/knowledge/documents/{documentId}/points` | replacePoints | 登录态；细粒度权限见权限矩阵 | documentId[path,必填]:integer/int64; version[header,可选]:string; body[必填]=application/json:ReplacePointsRequest | 200=*/*:ResultVoid |
| GET | `/api/knowledge/documents/{documentId}/relations` | listDocumentRelations | 登录态；细粒度权限见权限矩阵 | documentId[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultListDocumentRelationView |
| PUT | `/api/knowledge/documents/{documentId}/relations` | replaceDocumentRelations | 登录态；细粒度权限见权限矩阵 | documentId[path,必填]:integer/int64; version[header,可选]:string; body[必填]=application/json:ReplaceDocumentRelationsRequest | 200=*/*:ResultVoid |
| GET | `/api/knowledge/points/{pointId}/documents` | list | 登录态；细粒度权限见权限矩阵 | pointId[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultListDocumentSummary |
| PUT | `/api/knowledge/points/{pointId}/documents` | replace | 登录态；细粒度权限见权限矩阵 | pointId[path,必填]:integer/int64; version[header,可选]:string; body[必填]=application/json:ReplaceRequest | 200=*/*:ResultVoid |

### 知识空间

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/knowledge/spaces` | page | 登录态；细粒度权限见权限矩阵 | pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32; keyword[query,可选]:string; domainCode[query,可选]:string; version[header,可选]:string | 200=*/*:ResultPageDataSpaceView |
| POST | `/api/knowledge/spaces` | create_2 | 登录态；细粒度权限见权限矩阵 | version[header,可选]:string; body[必填]=application/json:CreateSpaceRequest | 200=*/*:ResultSpaceView |
| POST | `/api/knowledge/spaces/default` | ensureDefault | 登录态；细粒度权限见权限矩阵 | version[header,可选]:string | 200=*/*:ResultSpaceView |
| GET | `/api/knowledge/spaces/options` | options | 登录态；细粒度权限见权限矩阵 | - | 200=*/*:ResultListSpaceView |
| GET | `/api/knowledge/spaces/{id}` | get | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultSpaceView |
| PUT | `/api/knowledge/spaces/{id}` | update_2 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string; body[必填]=application/json:UpdateSpaceRequest | 200=*/*:ResultSpaceView |
| DELETE | `/api/knowledge/spaces/{id}` | delete_2 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultVoid |
| GET | `/api/knowledge/spaces/{id}/difficulty-scale` | difficultyScale | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultDifficultyScaleView |
| GET | `/api/knowledge/spaces/{id}/members` | members | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultListMemberView |
| PUT | `/api/knowledge/spaces/{id}/members` | replaceMembers | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string; body[必填]=application/json:array<MemberRequest> | 200=*/*:ResultVoid |

### 知识评测

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/knowledge/evaluations` | page_3 | 登录态；细粒度权限见权限矩阵 | spaceId[query,必填]:integer/int64; pageNum[query,可选]:integer/int32; pageSize[query,可选]:integer/int32; version[header,可选]:string | 200=*/*:ResultPageDataCaseView |
| POST | `/api/knowledge/evaluations` | create_5 | 登录态；细粒度权限见权限矩阵 | version[header,可选]:string; body[必填]=application/json:CreateCaseRequest | 200=*/*:ResultCaseView |
| POST | `/api/knowledge/evaluations/run` | run | 登录态；细粒度权限见权限矩阵 | version[header,可选]:string; body[必填]=application/json:RunRequest | 200=*/*:ResultRunResult |
| DELETE | `/api/knowledge/evaluations/{id}` | delete_22 | 登录态；细粒度权限见权限矩阵 | id[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultVoid |

### 知识路径

| 方法 | 路径 | 摘要 | 鉴权 | 请求 | 响应 |
|---|---|---|---|---|---|
| GET | `/api/knowledge/points/path` | findPath | 登录态；细粒度权限见权限矩阵 | fromId[query,必填]:integer/int64; toId[query,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultListLong |
| GET | `/api/knowledge/points/{pointId}/path` | path | 登录态；细粒度权限见权限矩阵 | pointId[path,必填]:integer/int64; version[header,可选]:string | 200=*/*:ResultListLong |
| GET | `/api/knowledge/points/{pointId}/prerequisites` | prerequisites | 登录态；细粒度权限见权限矩阵 | pointId[path,必填]:integer/int64; masteredIds[query,可选]:array<integer/int64>; version[header,可选]:string | 200=*/*:ResultListLong |

## 组件模型

| Schema | 类型 | 必填字段 | 字段定义 |
|---|---|---|---|
| `AbilityRadarResponse` | object | - | studentId:integer/int64; knowledgeId:integer/int64; abilities:object; overallMastery:number/double |
| `ActiveLeafRequest` | object | - | messageId:string |
| `AgentDefinition` | object | - | agentId:string; name:string; description:string; extInfo:object; currentVersion:string; createdAt:integer/int64; updatedAt:integer/int64; startNodeId:string; versions:object |
| `AgentDetailVO` | object | - | id:integer/int64; agentId:string; name:string; description:string; currentVersion:string; status:integer/int32; extInfo:object; versions:array<AgentVersionVO>; createTime:string/date-time; updateTime:string/date-time |
| `AgentRequest` | object | agentId, name | agentId*:string; name*:string; description:string; status:integer/int32 |
| `AgentStateFactoryAgentState` | - | - | - |
| `AgentVO` | object | - | id:integer/int64; agentId:string; name:string; description:string; currentVersion:string; status:integer/int32; extInfo:object; createTime:string/date-time; updateTime:string/date-time |
| `AgentVersion` | object | - | versionNumber:string; description:string; createdAt:integer/int64 |
| `AgentVersionDetailVO` | object | - | id:integer/int64; agentId:string; versionNumber:string; description:string; status:integer/int32; statusDesc:string; graphConfig:GraphConfigVO; canvasConfig:string; createTime:string/date-time; updateTime:string/date-time |
| `AgentVersionVO` | object | - | id:integer/int64; agentId:string; versionNumber:string; description:string; status:integer/int32; statusDesc:string; createTime:string/date-time; updateTime:string/date-time |
| `AiApp` | object | - | id:string; tenantId:TenantId; ownerUserId:UserId; name:string; description:string; status:string; publishedVersionId:string; createdAt:string/date-time; updatedAt:string/date-time |
| `AiAppPreview` | object | - | appId:string; appVersionId:string; status:string; promptHash:string; model:string; configuration:object; executable:boolean |
| `AiAppVersion` | object | - | id:string; appId:string; tenantId:TenantId; version:string; configJson:string; status:string; createdAt:string/date-time; publishedAt:string/date-time |
| `AiModelRequest` | object | modelName | platformId:integer/int64; modelName*:string; displayName:string; description:string; modelConfig:string; isDefault:string; sort:integer/int32; status:integer/int32 |
| `AiModelResponse` | object | - | id:integer/int64; platformId:integer/int64; modelName:string; displayName:string; description:string; modelConfig:string; platformName:string; isDefault:string; sort:integer/int32; status:integer/int32; createTime:string/date-time; updateTime:string/date-time |
| `AiModelVO` | object | - | id:integer/int64; platformId:integer/int64; modelName:string; displayName:string; description:string; modelConfig:string; platformName:string; isDefault:string; sort:integer/int32; status:integer/int32; createTime:string/date-time; updateTime:string/date-time |
| `AiPlatformRequest` | object | code, name | name*:string; code*:string; adapterType:string(OPENAI_COMPATIBLE,OLLAMA); baseUrl:string; apiKey:string; clearApiKey:boolean; temperature:number/double; maxTokens:integer/int32; maxRetries:integer/int32; availableModels:string; extraConfig:string; isDefault:string; status:integer/int32; sort:integer/int32; remark:string |
| `AiPlatformResponse` | object | - | id:integer/int64; name:string; code:string; adapterType:string(OPENAI_COMPATIBLE,OLLAMA); baseUrl:string; temperature:number/double; maxTokens:integer/int32; maxRetries:integer/int32; availableModels:string; extraConfig:string; isDefault:string; status:integer/int32; sort:integer/int32; remark:string; createTime:string/date-time; updateTime:string/date-time |
| `AiPlatformVO` | object | - | id:integer/int64; name:string; code:string; adapterType:string(OPENAI_COMPATIBLE,OLLAMA); baseUrl:string; temperature:number/double; maxTokens:integer/int32; maxRetries:integer/int32; availableModels:string; extraConfig:string; isDefault:string; status:integer/int32; sort:integer/int32; remark:string; createTime:string/date-time; updateTime:string/date-time |
| `AiRun` | object | - | id:string; tenantId:TenantId; ownerUserId:UserId; appId:string; appVersionId:string; sourceType:string(CONVERSATION,GENERATION,AGENT,KNOWLEDGE,MEMORY,TOOL,API); sourceId:string; parentRunId:string; traceId:string; conversationId:string; generationId:string; executionId:string; model:string; promptHash:string; status:string(CREATED,RUNNING,COMPLETED,FAILED,CANCELLED); promptTokens:integer/int64; completionTokens:integer/int64; estimatedUsage:boolean; costSnapshot:string; createdAt:string/date-time; completedAt:string/date-time; errorCode:string; version:integer/int64; lastEventSeq:integer/int64 |
| `AiRunEvent` | object | - | runId:string; tenantId:TenantId; seq:integer/int64; type:string(RUN_STARTED,TURN_STARTED,TURN_COMPLETED,STEP_STARTED,STEP_COMPLETED,PROMPT_ASSEMBLED,RETRIEVAL_STARTED,RETRIEVAL_COMPLETED,MODEL_STARTED,MODEL_BLOCK_STARTED,MODEL_DELTA,MODEL_REASONING_DELTA,MODEL_TOOL_CALL_DELTA,MODEL_BLOCK_COMPLETED,TOOL_REQUESTED,TOOL_APPROVAL_REQUIRED,TOOL_APPROVAL_DECIDED,TOOL_COMPLETED,MEMORY_READ,MEMORY_WRITE,MODEL_USAGE,MODEL_COMPLETED,RUN_COMPLETED,RUN_FAILED,RUN_CANCELLED); schemaVersion:integer/int32; turnId:string; stepId:string; parentEventSeq:integer/int64; conversationId:string; generationId:string; executionId:string; appId:string; appVersionId:string; providerRequestId:string; traceId:string; payload:string; redacted:boolean; createdAt:string/date-time |
| `AppExecutionRequest` | object | - | prompt:string; appVersionId:string; input:object |
| `AppRequest` | object | - | name:string; description:string |
| `AssignUserRolesRequest` | object | tenantId | userIds:array<integer/int64>; tenantId*:integer/int64 |
| `AuthCodeOptionVO` | object | - | id:integer/int64; name:string; code:string; module:string; resource:string; action:string; status:integer/int32; createTime:string/date-time |
| `AuthCodePageRequest` | object | - | pageSize:integer/int32; pageNum:integer/int32; orderByColumn:string; isAsc:string; orderFields:array<OrderField>; filterConditions:array<FilterCondition>; code:string; name:string |
| `AuthCodeRequest` | object | code | code*:string; name:string |
| `AuthCodeResponse` | object | - | id:integer/int64; code:string; name:string; status:integer/int32; createTime:string/date-time; updateTime:string/date-time |
| `BackupResult` | object | - | fileName:string; size:integer/int64; createdAt:string |
| `BaseNode` | object | - | config:NodeConfig; executionHistoryService:ExecutionHistoryService; executionPolicy:NodeExecutionPolicy; requiredInputs:array<NodeInputParam> |
| `BeginRequest` | object | fileName | fileName*:string; contentType:string; size:integer/int64; checksum:string; title:string |
| `CaptchaVO` | object | - | key:string; image:string; expireTime:integer/int64 |
| `CaseRequest` | object | - | input:string; expected:string; metadata:object |
| `CaseResult` | object | - | caseId:integer/int64; question:string; recallAtK:number/double; reciprocalRank:number/double; citationAccuracy:number/double; expectedDocumentIds:array<integer/int64>; returnedDocumentIds:array<integer/int64> |
| `CaseView` | object | - | id:integer/int64; spaceId:integer/int64; question:string; expectedDocIds:string; expectedAnswer:string |
| `ChangePasswordRequest` | object | newPassword, oldPassword | oldPassword*:string; newPassword*:string |
| `ChannelObject` | object | - | reducer:ReducerObject; default:- |
| `Chapter` | object | - | id:integer/int64; name:string; orderNo:integer/int32; sections:array<Section> |
| `ChapterRequest` | object | name, textbookId | id:integer/int64; textbookId*:integer/int64; name*:string; parentId:integer/int64; chapterOrder:integer/int32; status:integer/int32 |
| `ChapterResponse` | object | - | id:integer/int64; textbookId:integer/int64; parentId:integer/int64; name:string; chapterOrder:integer/int32; children:array<ChapterResponse> |
| `CharacterAsset` | object | - | id:string; tenantId:integer/int64; ownerUserId:integer/int64; card:CharacterCardV2; visibility:string; pngData:string/byte; createdAt:string/date-time; updatedAt:string/date-time |
| `CharacterCardV2` | object | - | spec:string; name:string; description:string; scenario:string; firstMessage:string; exampleDialogues:array<string>; systemPrompt:string; extensions:object; version:integer/int32 |
| `CharacterRequest` | object | - | card:CharacterCardV2; visibility:string |
| `ChatCompletionRequest` | object | - | model:string; platform:string; messages:array<object>; stream:boolean; store:boolean; temperature:number/double; maxOutputTokens:integer/int32; tools:array<object>; conversationId:string; reasoningEffort:string |
| `CodeLoginRequest` | object | captchaKey, code, phone | phone*:string; code*:string; captchaKey*:string |
| `CompileConfig` | - | - | - |
| `CompiledGraphAgentState` | object | - | stateGraph:StateGraphAgentState; maxIterations:integer/int32; compileConfig:CompileConfig |
| `CompleteReviewRequest` | object | - | studentId:integer/int64; resultScore:number/double |
| `ConditionEdge` | object | - | from:string; defaultTarget:string; functionCondition:-; nodeMappings:object; predicateConditions:array<PredicateCondition> |
| `ConditionalEdgeDTO` | object | - | defaultTarget:string; nodeMappings:object; conditionType:string |
| `ConfigApplyResult` | object | - | status:string; revision:integer/int64; restartRequired:boolean; message:string; issues:array<string> |
| `ConfigChangeSet` | object | - | expectedVersion:integer/int64; values:object; secrets:object |
| `ConfigFieldDescriptor` | object | - | key:string; label:string; type:string; applyMode:string; sensitive:boolean; source:string; editable:boolean; effectiveValue:string; savedValue:string; configured:boolean; supported:boolean; unsupportedReason:string |
| `ConfigResponse` | object | - | version:integer/int64; fields:array<ConfigFieldDescriptor> |
| `ContentPart` | object | - | type:string; text:string; mediaUri:string; mimeType:string; metadata:object |
| `Conversation` | object | - | id:string; tenantId:integer/int64; ownerUserId:integer/int64; sceneType:string; title:string; status:string(ACTIVE,ARCHIVED,DELETED); parentConversationId:string; branchFromMessageId:string; activeLeafMessageId:string; rollingSummary:string; platform:string; model:string; version:integer/int64; createdAt:string/date-time; updatedAt:string/date-time |
| `ConversationMessage` | object | - | id:string; conversationId:string; parentMessageId:string; sourceMessageId:string; role:string(SYSTEM,USER,ASSISTANT,TOOL); contentParts:array<ContentPart>; toolCall:object; status:string(PENDING,STREAMING,COMPLETED,CANCELLED,FAILED,DELETED); sequence:integer/int32; generationId:string; createdAt:string/date-time; updatedAt:string/date-time |
| `CourseDetailResponse` | object | - | course:CourseResponse; chapters:array<Chapter> |
| `CourseRequest` | object | name | id:integer/int64; name*:string; subjectCode:string; grade:integer/int32; description:string; coverUrl:string; textbookId:integer/int64; teacherId:integer/int64; totalHours:integer/int32; status:integer/int32 |
| `CourseResponse` | object | - | id:integer/int64; name:string; description:string; subjectCode:string; grade:integer/int32; textbookId:integer/int64; teacherId:integer/int64; coverUrl:string; totalHours:integer/int32; status:integer/int32 |
| `CreateCaseRequest` | object | question | spaceId:integer/int64; question*:string; expectedDocIds:string; expectedAnswer:string |
| `CreateConversationRequest` | object | - | sceneType:string; title:string; platform:string; model:string; systemPrompt:string |
| `CreatePointRequest` | object | code, name | code*:string; name*:string; description:string; difficultyLevel:integer/int32; category:string; tags:string |
| `CreateRequest` | object | - | name:string; template:string; variables:array<string> |
| `CreateSpaceRequest` | object | code, name | code*:string; name*:string; domainCode:string; description:string; accessMode:string; reviewMode:string; bindingMode:string; difficultyScaleId:integer/int64; embeddingProfile:string; rerankProfile:string; chunkStrategy:string; chunkSize:integer/int32; chunkOverlap:integer/int32 |
| `DailyTaskResponse` | object | - | id:integer/int64; knowledgeId:integer/int64; knowledgeName:string; planDate:string; status:integer/int32; statusDesc:string; orderNo:integer/int32 |
| `DataSourceConfig` | object | - | type:string; url:string; dictType:string; labelKey:string; valueKey:string; dependsOn:string |
| `DatasetRequest` | object | - | name:string; description:string |
| `DictPageRequest` | object | - | pageSize:integer/int32; pageNum:integer/int32; orderByColumn:string; isAsc:string; orderFields:array<OrderField>; filterConditions:array<FilterCondition> |
| `DictRequest` | object | - | dictType:string; dictLabel:string; dictValue:string; dictSort:integer/int32; cssClass:string; listClass:string; isDefault:string; remark:string; status:integer/int32 |
| `DictVO` | object | - | id:integer/int64; tenantId:integer/int64; dictType:string; dictLabel:string; dictValue:string; dictSort:integer/int32; cssClass:string; listClass:string; isDefault:string; status:string; remark:string; createTime:string/date-time; updateTime:string/date-time |
| `DiffRequest` | object | - | fromVersion:integer/int32; toVersion:integer/int32 |
| `DifficultyLevelView` | object | - | level:integer/int32; label:string; description:string |
| `DifficultyScaleView` | object | - | id:integer/int64; code:string; name:string; description:string; levelCount:integer/int32; levels:array<DifficultyLevelView> |
| `DocumentRelationRequest` | object | - | documentId:integer/int64; relationType:string |
| `DocumentRelationView` | object | - | id:integer/int64; sourceDocumentId:integer/int64; targetDocumentId:integer/int64; relationType:string; targetTitle:string |
| `DocumentSummary` | object | - | id:integer/int64; spaceId:integer/int64; title:string; docType:string; lifecycleStatus:string; parseStatus:string |
| `DocumentView` | object | - | id:integer/int64; spaceId:integer/int64; currentVersionId:integer/int64; title:string; docType:string; source:string; lifecycleStatus:string; parseStatus:string; objectKey:string; mimeType:string; fileSize:integer/int64; checksum:string; createTime:string/date-time; updateTime:string/date-time |
| `EdgeRequest` | object | sourceNodeId, targetNodeId | sourceNodeId*:string; targetNodeId*:string; edgeType:string; conditionMappings:object; defaultTarget:string; conditionType:string |
| `EditRequest` | object | - | content:string |
| `EvalCase` | object | - | id:string; datasetId:string; tenantId:integer/int64; input:string; expected:string; metadata:object; createdAt:string/date-time |
| `EvalDataset` | object | - | id:string; tenantId:integer/int64; ownerUserId:integer/int64; name:string; description:string; createdAt:string/date-time |
| `EvalResult` | object | - | caseId:string; metric:string(EXACT_MATCH,CONTAINS,JSON_SCHEMA,TOOL_CALL_SCHEMA,CITATION_COVERAGE,RETRIEVAL_HIT,TOKEN_BUDGET,COST_BUDGET); score:number/double; passed:boolean; detail:string |
| `EvalRun` | object | - | id:string; datasetId:string; tenantId:integer/int64; ownerUserId:integer/int64; appVersionId:string; metric:string(EXACT_MATCH,CONTAINS,JSON_SCHEMA,TOOL_CALL_SCHEMA,CITATION_COVERAGE,RETRIEVAL_HIT,TOKEN_BUDGET,COST_BUDGET); status:string; passRate:number/double; results:array<EvalResult>; createdAt:string/date-time; completedAt:string/date-time |
| `EventRequest` | object | content, eventType, namespace, subjectId, subjectType | namespace*:string; subjectType*:string; subjectId*:string; eventType*:string; content*:string; occurredAt:string/date-time; sourceType:string; sourceId:string; attributes:object; confidence:number/double; importance:number/double; confirmationPolicy:string(AUTO,REQUIRED,DISABLED) |
| `ExamCompositionQuestion` | object | questionId, score | questionId*:integer/int64; score*:number |
| `ExamCompositionRequest` | object | sections | sections*:array<ExamCompositionSection> |
| `ExamCompositionSection` | object | name, questions | name*:string; questions*:array<ExamCompositionQuestion> |
| `ExamPaperOption` | object | - | value:string; label:string |
| `ExamPaperQuestion` | object | - | id:integer/int64; questionId:integer/int64; title:string; type:string; score:number; options:array<ExamPaperOption> |
| `ExamPaperResponse` | object | - | examId:integer/int64; attemptId:integer/int64; name:string; subjectCode:string; grade:integer/int32; durationMin:integer/int32; totalScore:integer/int32; deadlineAt:string/date-time; sections:array<ExamPaperSection> |
| `ExamPaperSection` | object | - | id:integer/int64; name:string; orderNo:integer/int32; questions:array<ExamPaperQuestion> |
| `ExamQuestionResult` | object | - | questionId:integer/int64; title:string; answer:string; correctAnswer:string; analysis:string; score:number; maxScore:number |
| `ExamRequest` | object | durationMin, grade, name, subjectCode, totalScore, type | id:integer/int64; name*:string; type*:string; subjectCode*:string; grade*:integer/int32; teacherId:integer/int64; durationMin*:integer/int32; totalScore*:integer/int32; status:integer/int32; startTime:string/date-time; endTime:string/date-time |
| `ExamResponse` | object | - | id:integer/int64; name:string; type:string; subjectCode:string; grade:integer/int32; teacherId:integer/int64; durationMin:integer/int32; totalScore:integer/int32; status:integer/int32; startTime:string/date-time; endTime:string/date-time |
| `ExamResultResponse` | object | - | attemptId:integer/int64; examId:integer/int64; status:string; score:number; totalScore:number; submittedAt:string/date-time; questions:array<ExamQuestionResult> |
| `ExamSubmissionAnswer` | object | questionId | questionId*:integer/int64; answer:string |
| `ExamSummaryResponse` | object | - | examId:integer/int64; name:string; type:string; subjectCode:string; grade:integer/int32; durationMin:integer/int32; totalScore:integer/int32; attemptId:integer/int64; attemptStatus:string; deadlineAt:string/date-time; score:number |
| `ExchangeRequest` | object | - | grant:string |
| `ExecutionHistoryService` | - | - | - |
| `FieldMeta` | object | - | key:string; label:string; type:string; defaultValue:-; required:boolean; options:object; description:string; source:DataSourceConfig |
| `FileView` | object | - | key:string; name:string; size:integer/int64; contentType:string; lastModified:string/date-time; url:string; storageType:string |
| `FilterCondition` | object | - | field:string; operator:string(EQ,NE,GT,GE,LT,LE,LIKE,IN,NOT_IN,IS_NULL,IS_NOT_NULL); value:- |
| `ForgetPasswordRequest` | object | captchaKey, code, email, newPassword | email*:string/email; newPassword*:string; code*:string; captchaKey*:string |
| `GenerationEvent` | object | - | generationRunId:string; sequence:integer/int32; type:string(STARTED,BLOCK_STARTED,DELTA,METADATA,REASONING_DELTA,TOOL_CALL,BLOCK_COMPLETED,USAGE,COMPLETED,FAILED,CANCELLED); payload:string; createdAt:string/date-time |
| `GenerationRun` | object | - | id:string; conversationId:string; inputMessageId:string; assistantMessageId:string; speakerId:string; platform:string; model:string; status:string(CREATED,RUNNING,COMPLETED,CANCELLED,FAILED); promptTokens:integer/int64; completionTokens:integer/int64; latencyMs:integer/int64; errorCode:string; lastEventSequence:integer/int32; cancelRequested:boolean; version:integer/int64; createdAt:string/date-time; updatedAt:string/date-time; runtimeRunId:string |
| `Graph` | object | - | name:string; description:string; nodes:object; edges:object; conditionalEdges:object; channels:object; startNode:string; endNode:string; compiledGraph:CompiledGraphAgentState; compiled:boolean |
| `GraphConfigRequest` | object | - | name:string; description:string; startNode:string; endNode:string; nodes:object; edges:object; conditionalEdges:object |
| `GraphConfigVO` | object | - | name:string; description:string; startNode:string; endNode:string; nodes:object; edges:object; conditionalEdges:object |
| `GraphValidationVO` | object | - | valid:boolean; errors:array<string>; warnings:array<string> |
| `GroupChat` | object | - | id:string; name:string; participants:array<Participant>; speakerPolicy:string(MANUAL,ROUND_ROBIN,MODEL_ROUTED); maxTurns:integer/int32; tokenBudget:integer/int32 |
| `GroupChatAsset` | object | - | id:string; tenantId:integer/int64; ownerUserId:integer/int64; group:GroupChat; createdAt:string/date-time; updatedAt:string/date-time |
| `GroupRequest` | object | - | name:string; participants:array<Participant>; speakerPolicy:string(MANUAL,ROUND_ROBIN,MODEL_ROUTED); maxTurns:integer/int32; tokenBudget:integer/int32 |
| `GroupTurnRun` | object | - | decision:TurnDecision; generationId:string; speakerId:string |
| `HybridHit` | object | - | chunkId:integer/int64; documentId:integer/int64; content:string; highlight:string; bm25Score:number/double; vectorScore:number/double; rrfScore:number/double; rerankScore:number/double |
| `HybridRecommendResponse` | object | - | studentId:integer/int64; knowledgeTop:array<KnowledgeRecommendResponse>; questionTop:array<QuestionRecommendResponse>; resourceTop:array<ResourceRecommendResponse>; reviewTop:array<QuestionRecommendResponse>; overallAdvice:string; generateTime:integer/int64 |
| `IdNameOptionVO` | object | - | id:integer/int64; name:string; code:string; value:string |
| `ImportRequest` | object | - | format:string; previewToken:string; title:string; sceneType:string; platform:string; model:string; systemPrompt:string; content:string |
| `ImportUrlRequest` | object | url | url*:string; title:string |
| `ImportedMessage` | object | - | role:string; content:string |
| `IntentDefRequest` | object | agentId, code, name | agentId*:string; code*:string; name*:string; description:string; category:string; priority:integer/int32; confidenceThreshold:number/double; targetNode:string; status:integer/int32 |
| `IntentDefVO` | object | - | id:integer/int64; agentId:string; name:string; code:string; category:string; description:string; status:string; createTime:string/date-time; updateTime:string/date-time |
| `JobView` | object | - | id:integer/int64; jobKey:string; jobType:string; spaceId:integer/int64; documentId:integer/int64; versionId:integer/int64; status:string; stage:string; progress:integer/int32; attempts:integer/int32; maxAttempts:integer/int32; errorMessage:string; heartbeatTime:string/date-time; startedTime:string/date-time; finishedTime:string/date-time; createTime:string/date-time |
| `KnowledgeAuditResponse` | object | - | id:integer/int64; tenantId:integer/int64; spaceId:integer/int64; resourceType:string; resourceId:integer/int64; action:string; detailJson:string; status:integer/int32; delFlag:integer/int32; createTime:string/date-time; updateTime:string/date-time |
| `KnowledgeDocumentDTO` | object | - | id:integer/int64; title:string; content:string; docType:string; source:string; knowledgeIds:array<integer/int64> |
| `KnowledgeGraphResponse` | object | - | node:KnowledgeResponse; parentNodes:array<KnowledgeResponse>; childNodes:array<KnowledgeResponse>; relatedNodes:array<KnowledgeResponse> |
| `KnowledgeRecommendResponse` | object | - | knowledgeId:integer/int64; knowledgeName:string; mastery:number/double; recommendType:string; reason:string; score:integer/int32 |
| `KnowledgeResponse` | object | - | id:integer/int64; code:string; name:string; description:string; difficulty:integer/int32; category:string; tags:string; parentIds:array<integer/int64>; childIds:array<integer/int64>; documents:array<KnowledgeDocumentDTO> |
| `LogChunk` | object | - | fileName:string; lines:array<string>; nextCursor:string; rotated:boolean; truncated:boolean; nextOffset:integer/int64 |
| `LogFile` | object | - | name:string; label:string; sizeBytes:integer/int64; modifiedAt:string/date-time |
| `LogFilesResponse` | object | - | files:array<LogFile> |
| `LoginRequest` | object | password, username | username*:string; password*:string; captcha:string; captchaKey:string; emailCode:string; roleId:integer/int64; email:string; phone:string |
| `LoginResponseVO` | object | - | id:integer/int64; realName:string; roles:array<string>; username:string; homePath:string; accessToken:string; tokenType:string; expiresIn:integer/int64; currentTenantId:integer/int64; homeTenantId:integer/int64; switchMode:string; tenantName:string; tenants:array<TenantInfoVO>; subTenants:array<TenantContextVO> |
| `LorebookAsset` | object | - | id:string; tenantId:integer/int64; ownerUserId:integer/int64; entry:LorebookEntry; createdAt:string/date-time; updatedAt:string/date-time |
| `LorebookEntry` | object | - | id:string; keys:array<string>; content:string; priority:integer/int32; insertionPosition:string; tokenBudget:integer/int32; enabled:boolean |
| `ManualNonExecutionResolutionRequest` | object | externalNonExecutionConfirmed | externalNonExecutionConfirmed*:boolean |
| `ManualResolutionRequest` | object | externalSuccessConfirmed | externalSuccessConfirmed*:boolean |
| `McpToolDescriptor` | object | - | name:string; description:string; serverId:string; parameters:object; tags:array<string>; category:string; builtin:boolean; registeredAt:integer/int64 |
| `MemberRequest` | object | principalId, principalType, spaceRole | principalType*:string; principalId*:integer/int64; spaceRole*:string |
| `MemberView` | object | - | id:integer/int64; spaceId:integer/int64; principalType:string; principalId:integer/int64; spaceRole:string |
| `MemoryEdge` | object | - | id:string; tenantId:TenantId; sourceNodeId:string; targetNodeId:string; graphType:string(TEMPORAL,SEMANTIC,CAUSAL,ENTITY); relationType:string(after,before,about,similar,causes); directed:boolean; weight:number/double; confidence:number/double; origin:string(RULE,DOMAIN,MODEL); evidenceSource:string; active:boolean; createdAt:string/date-time |
| `MemoryEvent` | object | - | id:string; tenantId:TenantId; namespace:string; subjectType:string; subjectId:string; eventType:string; content:string; occurredAt:string/date-time; sourceType:string; sourceId:string; attributes:object; confidence:number/double; importance:number/double; status:string(CANDIDATE,ACTIVE,SUPERSEDED,REVOKED); confirmationPolicy:string(AUTO,REQUIRED,DISABLED); createdAt:string/date-time; updatedAt:string/date-time |
| `MemoryPath` | object | - | event:MemoryEvent; score:number/double; edges:array<MemoryEdge> |
| `MemoryRetrievalResult` | object | - | paths:array<MemoryPath>; traceId:string |
| `MemoryRetrievalTrace` | object | - | id:string; tenantId:TenantId; namespace:string; queryText:string; anchorEventIds:array<string>; graphWeights:object; relationPaths:array<array<string>>; filteredEventIds:array<string>; resultEventIds:array<string>; createdAt:string/date-time |
| `MenuPageRequest` | object | - | pageSize:integer/int32; pageNum:integer/int32; orderByColumn:string; isAsc:string; orderFields:array<OrderField>; filterConditions:array<FilterCondition>; name:string; code:string; type:string; status:integer/int32 |
| `MenuRequest` | object | name, type | name*:string; code:string; type*:string; path:string; redirect:string; icon:string; component:string; layout:string; keepAlive:boolean; method:string; description:string; show:boolean; status:string; order:integer/int32; pid:integer/int64 |
| `MenuVO` | object | - | id:integer/int64; name:string; code:string; type:string; path:string; redirect:string; icon:string; component:string; layout:string; keepAlive:boolean; method:string; description:string; show:boolean; status:integer/int32; order:integer/int32; delFlag:integer/int32; createTime:string/date-time; updateTime:string/date-time; children:array<MenuVO>; pid:integer/int64 |
| `MessageRequest` | object | - | content:string; platform:string; model:string |
| `MetaVO` | object | - | title:string; activeIcon:string; activePath:string; affixTab:boolean; affixTabOrder:integer/int32; authority:array<string>; badge:string; badgeType:string; badgeVariants:string; fullPathKey:boolean; hideChildrenInMenu:boolean; hideInBreadcrumb:boolean; hideInMenu:boolean; hideInTab:boolean; icon:string; iframeSrc:string; ignoreAccess:boolean; keepAlive:boolean; link:string; loaded:boolean; maxNumOfOpenTab:integer/int32; menuVisibleWithForbidden:boolean; noBasicLayout:boolean; openInNewWindow:boolean; order:integer/int32; query:- |
| `MetricSnapshot` | object | - | capturedAt:string/date-time; values:object |
| `MetricsResponse` | object | - | samples:array<MetricSnapshot> |
| `ModelProviderCapabilities` | object | - | provider:string; model:string; features:array<string>; contextWindow:integer/int32; streaming:boolean; tools:boolean; parallelTools:boolean; multimodal:boolean; jsonSchema:boolean; reasoningLevels:array<string>; maxOutputTokens:integer/int32; streamUsage:boolean; cacheUsage:boolean; cancellation:boolean |
| `ModelRoutePolicy` | object | - | id:string; tenantId:integer/int64; name:string; orderedModels:array<string>; timeoutMs:integer/int32; fallbackOnError:boolean; maxTokens:integer/int64 |
| `NodeConfig` | object | - | nodeId:string; nodeName:string; description:string; nodeType:NodeType; enabled:boolean; timeout:integer/int64; retryCount:integer/int32; retryInterval:integer/int64; properties:object; errorStrategy:string; logLevel:string |
| `NodeConfigDTO` | object | - | nodeName:string; description:string; nodeType:string; enabled:boolean; timeout:integer/int64; retryCount:integer/int32; retryInterval:integer/int64; errorStrategy:string; logLevel:string; properties:object; config:object |
| `NodeConfigRequest` | object | nodeId, nodeName, nodeType | nodeId*:string; nodeName*:string; nodeType*:string; description:string; enabled:boolean; timeout:integer/int64; retryCount:integer/int32; retryInterval:integer/int64; errorStrategy:string; logLevel:string; properties:object; config:object |
| `NodeExecutionPolicy` | - | - | - |
| `NodeInputParam` | object | - | name:string; type:string; source:string(API_REQUEST,CONFIG_VALUE,PREVIOUS_NODE,DEFAULT_VALUE); required:boolean; description:string; defaultValue:- |
| `NodeType` | object | - | code:string; name:string; description:string; builtIn:boolean |
| `NodeTypeMetaVO` | object | - | code:string; name:string; description:string; icon:string; color:string; fields:array<FieldMeta> |
| `OrderField` | object | - | column:string; direction:string(ASC,DESC) |
| `OverviewResponse` | object | - | totalStudyDays:integer/int32; totalKnowledge:integer/int32; masteredKnowledge:integer/int32; totalQuestions:integer/int32; accuracy:number/double; weeklyHours:number/double; streakDays:integer/int32 |
| `PageDataAgentVO` | object | - | items:array<AgentVO>; total:integer/int64 |
| `PageDataAiModelVO` | object | - | items:array<AiModelVO>; total:integer/int64 |
| `PageDataAiPlatformVO` | object | - | items:array<AiPlatformVO>; total:integer/int64 |
| `PageDataAuthCodeOptionVO` | object | - | items:array<AuthCodeOptionVO>; total:integer/int64 |
| `PageDataCaseView` | object | - | items:array<CaseView>; total:integer/int64 |
| `PageDataCourseResponse` | object | - | items:array<CourseResponse>; total:integer/int64 |
| `PageDataDictVO` | object | - | items:array<DictVO>; total:integer/int64 |
| `PageDataDocumentView` | object | - | items:array<DocumentView>; total:integer/int64 |
| `PageDataExamResponse` | object | - | items:array<ExamResponse>; total:integer/int64 |
| `PageDataExamSummaryResponse` | object | - | items:array<ExamSummaryResponse>; total:integer/int64 |
| `PageDataIntentDefVO` | object | - | items:array<IntentDefVO>; total:integer/int64 |
| `PageDataJobView` | object | - | items:array<JobView>; total:integer/int64 |
| `PageDataKnowledgeAuditResponse` | object | - | items:array<KnowledgeAuditResponse>; total:integer/int64 |
| `PageDataMenuVO` | object | - | items:array<MenuVO>; total:integer/int64 |
| `PageDataPointView` | object | - | items:array<PointView>; total:integer/int64 |
| `PageDataQuestionResponse` | object | - | items:array<QuestionResponse>; total:integer/int64 |
| `PageDataResourceResponse` | object | - | items:array<ResourceResponse>; total:integer/int64 |
| `PageDataRoleVO` | object | - | items:array<RoleVO>; total:integer/int64 |
| `PageDataSpaceView` | object | - | items:array<SpaceView>; total:integer/int64 |
| `PageDataStudentResponse` | object | - | items:array<StudentResponse>; total:integer/int64 |
| `PageDataSubjectResponse` | object | - | items:array<SubjectResponse>; total:integer/int64 |
| `PageDataTenantVO` | object | - | items:array<TenantVO>; total:integer/int64 |
| `PageDataTextbookResponse` | object | - | items:array<TextbookResponse>; total:integer/int64 |
| `PageDataUserVO` | object | - | items:array<UserVO>; total:integer/int64 |
| `ParameterInfo` | object | - | type:string; description:string; required:boolean; defaultValue:- |
| `Participant` | object | - | id:string; displayName:string; characterId:string |
| `Persona` | object | - | id:string; ownerUserId:integer/int64; name:string; identity:string; tone:string; visibility:string; attributes:object |
| `PersonaAsset` | object | - | id:string; tenantId:integer/int64; ownerUserId:integer/int64; persona:Persona; createdAt:string/date-time; updatedAt:string/date-time |
| `PluginInfoVO` | object | - | id:string; name:string; version:string; description:string; state:string; loadedAt:string |
| `PluginMarketEntry` | object | - | id:string; version:string; source:string; manifest:string; signature:string; publisherKey:string; permissions:array<string>; checksum:string; updatePolicy:string; publishedAt:string/date-time; enabled:boolean |
| `PointView` | object | - | id:integer/int64; spaceId:integer/int64; code:string; name:string; description:string; difficultyLevel:integer/int32; category:string; tags:string |
| `PracticeCheckRequest` | object | answer | answer*:string |
| `PracticeCheckResponse` | object | - | questionId:integer/int64; correct:boolean; correctAnswer:string; analysis:string |
| `PracticeQuestionResponse` | object | - | id:integer/int64; title:string; type:string; subjectCode:string; grade:integer/int32; options:array<ExamPaperOption> |
| `PracticeSubmissionRequest` | object | answer, submissionKey | answer*:string; submissionKey*:string |
| `PracticeSubmissionResponse` | object | - | recordId:integer/int64; questionId:integer/int64; correct:boolean; correctAnswer:string; analysis:string |
| `PredicateCondition` | object | - | predicate:-; target:string |
| `Preview` | object | - | token:string; expiresAt:string/date-time; messages:array<ImportedMessage> |
| `PreviewRequest` | object | - | template:string; variables:object |
| `PromptDiff` | object | - | templateId:string; fromVersion:integer/int32; toVersion:integer/int32; changes:array<string> |
| `PromptPreview` | object | - | content:string; estimatedTokens:integer/int64; variables:array<string> |
| `PromptPreviewRequest` | object | - | body:string; variables:object |
| `PromptRequest` | object | - | templateId:string; version:integer/int32; status:string; body:string; variableSchema:object; testCases:array<string> |
| `PromptTemplate` | object | - | id:string; tenantId:integer/int64; ownerUserId:integer/int64; name:string; template:string; variables:array<string>; status:string; createdAt:string/date-time; updatedAt:string/date-time |
| `PromptTemplateVersion` | object | - | id:string; templateId:string; version:integer/int32; status:string; body:string; variableSchema:object; testCases:array<string>; createdAt:string/date-time; publishedAt:string/date-time |
| `PromptTestRequest` | object | - | version:integer/int32; variables:object |
| `PromptTestRun` | object | - | templateId:string; version:integer/int32; renderedCases:array<string>; estimatedTokens:integer/int32 |
| `ProviderHealth` | object | - | provider:string; model:string; healthy:boolean; consecutiveFailures:integer/int32; checkedAt:string/date-time; message:string |
| `PublishRequest` | object | - | version:integer/int32 |
| `QueryRequest` | object | namespace, subjectId, subjectType, text | namespace*:string; subjectType*:string; subjectId*:string; text*:string; graphTypes:array<string(TEMPORAL,SEMANTIC,CAUSAL,ENTITY)>; from:string/date-time; to:string/date-time; maxDepth:integer/int32; maxNodes:integer/int32; maxTokens:integer/int32; intent:string(SEMANTIC,TEMPORAL,CAUSAL,ENTITY,HYBRID) |
| `QuestionRecommendResponse` | object | - | questionId:integer/int64; title:string; type:string; difficulty:integer/int32; knowledgeId:integer/int64; knowledgeName:string; recommendType:string; reason:string; score:integer/int32 |
| `QuestionRequest` | object | answer, difficulty, grade, subjectCode, title, type | id:integer/int64; title*:string; type*:string; purpose:string(PRACTICE,EXAM_PRIVATE); code:string; subjectCode*:string; grade*:integer/int32; difficulty*:integer/int32; abilityDimension:string; options:string; answer*:string; analysis:string; tags:string; status:integer/int32 |
| `QuestionResponse` | object | - | id:integer/int64; code:string; type:string; purpose:string(PRACTICE,EXAM_PRIVATE); subjectCode:string; grade:integer/int32; difficulty:integer/int32; abilityDimension:string; title:string; options:string; answer:string; analysis:string; tags:string; usedCount:integer/int64 |
| `RebuildRequest` | object | spaceId | spaceId*:integer/int64 |
| `ReducerObject` | - | - | - |
| `RefreshTokenRequest` | object | accessToken | accessToken*:string |
| `RegisterAgentRequest` | object | - | agentId:string; name:string; description:string; versionNumber:string; versionDescription:string; graph:Graph |
| `RelationRequest` | object | sourceId, targetId, type | sourceId*:integer/int64; targetId*:integer/int64; type*:string(PRE,NEXT,INCLUDE,RELATED,SIMILAR,BELONG); weight:number/double |
| `RelationView` | object | - | sourceId:integer/int64; targetId:integer/int64; relationType:string; weight:number/double; source:KnowledgeResponse; target:KnowledgeResponse |
| `ReplaceDocumentRelationsRequest` | object | relations | relations*:array<DocumentRelationRequest> |
| `ReplacePointsRequest` | object | pointIds | pointIds*:array<integer/int64>; relationType:string |
| `ReplaceRequest` | object | documentIds | documentIds*:array<integer/int64>; relationType:string |
| `Request` | object | appId, prompt | appId*:string; appVersionId:string; prompt*:string; sourceMessageId:string |
| `ResetPasswordRequest` | object | - | password:string |
| `ResourceRecommendResponse` | object | - | resourceId:integer/int64; title:string; type:string; knowledgeId:integer/int64; knowledgeName:string; recommendType:string; reason:string; score:integer/int32 |
| `ResourceRequest` | object | name, type, url | id:integer/int64; name*:string; type*:string; subjectCode:string; grade:integer/int32; difficulty:integer/int32; coverUrl:string; url*:string; description:string; status:integer/int32 |
| `ResourceResponse` | object | - | id:integer/int64; name:string; type:string; url:string; subjectCode:string; grade:integer/int32; difficulty:integer/int32; coverUrl:string; description:string; viewCount:integer/int64 |
| `ResponsesRequest` | object | - | model:string; platform:string; input:-; stream:boolean; store:boolean; temperature:number/double; maxOutputTokens:integer/int32; tools:array<object>; conversationId:string; reasoningEffort:string |
| `RestoreCheckResult` | object | - | valid:boolean; entries:integer/int64; errors:array<string> |
| `RestoreRequest` | object | - | expectedVersion:integer/int64 |
| `ResultAbilityRadarResponse` | object | - | code:integer/int32; data:AbilityRadarResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultAgentDefinition` | object | - | code:integer/int32; data:AgentDefinition; message:string; error:string; success:boolean; traceId:string |
| `ResultAgentDetailVO` | object | - | code:integer/int32; data:AgentDetailVO; message:string; error:string; success:boolean; traceId:string |
| `ResultAgentVO` | object | - | code:integer/int32; data:AgentVO; message:string; error:string; success:boolean; traceId:string |
| `ResultAgentVersionDetailVO` | object | - | code:integer/int32; data:AgentVersionDetailVO; message:string; error:string; success:boolean; traceId:string |
| `ResultAgentVersionVO` | object | - | code:integer/int32; data:AgentVersionVO; message:string; error:string; success:boolean; traceId:string |
| `ResultAiApp` | object | - | code:integer/int32; data:AiApp; message:string; error:string; success:boolean; traceId:string |
| `ResultAiAppPreview` | object | - | code:integer/int32; data:AiAppPreview; message:string; error:string; success:boolean; traceId:string |
| `ResultAiAppVersion` | object | - | code:integer/int32; data:AiAppVersion; message:string; error:string; success:boolean; traceId:string |
| `ResultAiModelVO` | object | - | code:integer/int32; data:AiModelVO; message:string; error:string; success:boolean; traceId:string |
| `ResultAiPlatformResponse` | object | - | code:integer/int32; data:AiPlatformResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultAiPlatformVO` | object | - | code:integer/int32; data:AiPlatformVO; message:string; error:string; success:boolean; traceId:string |
| `ResultAiRun` | object | - | code:integer/int32; data:AiRun; message:string; error:string; success:boolean; traceId:string |
| `ResultAuthCodeResponse` | object | - | code:integer/int32; data:AuthCodeResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultBackupResult` | object | - | code:integer/int32; data:BackupResult; message:string; error:string; success:boolean; traceId:string |
| `ResultBoolean` | object | - | code:integer/int32; data:boolean; message:string; error:string; success:boolean; traceId:string |
| `ResultCaptchaVO` | object | - | code:integer/int32; data:CaptchaVO; message:string; error:string; success:boolean; traceId:string |
| `ResultCaseView` | object | - | code:integer/int32; data:CaseView; message:string; error:string; success:boolean; traceId:string |
| `ResultChapterResponse` | object | - | code:integer/int32; data:ChapterResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultCharacterAsset` | object | - | code:integer/int32; data:CharacterAsset; message:string; error:string; success:boolean; traceId:string |
| `ResultConversation` | object | - | code:integer/int32; data:Conversation; message:string; error:string; success:boolean; traceId:string |
| `ResultConversationMessage` | object | - | code:integer/int32; data:ConversationMessage; message:string; error:string; success:boolean; traceId:string |
| `ResultCourseDetailResponse` | object | - | code:integer/int32; data:CourseDetailResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultCourseResponse` | object | - | code:integer/int32; data:CourseResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultDictVO` | object | - | code:integer/int32; data:DictVO; message:string; error:string; success:boolean; traceId:string |
| `ResultDifficultyScaleView` | object | - | code:integer/int32; data:DifficultyScaleView; message:string; error:string; success:boolean; traceId:string |
| `ResultDocumentView` | object | - | code:integer/int32; data:DocumentView; message:string; error:string; success:boolean; traceId:string |
| `ResultEvalCase` | object | - | code:integer/int32; data:EvalCase; message:string; error:string; success:boolean; traceId:string |
| `ResultEvalDataset` | object | - | code:integer/int32; data:EvalDataset; message:string; error:string; success:boolean; traceId:string |
| `ResultEvalRun` | object | - | code:integer/int32; data:EvalRun; message:string; error:string; success:boolean; traceId:string |
| `ResultExamPaperResponse` | object | - | code:integer/int32; data:ExamPaperResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultExamResponse` | object | - | code:integer/int32; data:ExamResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultExamResultResponse` | object | - | code:integer/int32; data:ExamResultResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultFileView` | object | - | code:integer/int32; data:FileView; message:string; error:string; success:boolean; traceId:string |
| `ResultGenerationRun` | object | - | code:integer/int32; data:GenerationRun; message:string; error:string; success:boolean; traceId:string |
| `ResultGraphValidationVO` | object | - | code:integer/int32; data:GraphValidationVO; message:string; error:string; success:boolean; traceId:string |
| `ResultGroupChatAsset` | object | - | code:integer/int32; data:GroupChatAsset; message:string; error:string; success:boolean; traceId:string |
| `ResultGroupTurnRun` | object | - | code:integer/int32; data:GroupTurnRun; message:string; error:string; success:boolean; traceId:string |
| `ResultHybridRecommendResponse` | object | - | code:integer/int32; data:HybridRecommendResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultIntentDefVO` | object | - | code:integer/int32; data:IntentDefVO; message:string; error:string; success:boolean; traceId:string |
| `ResultJobView` | object | - | code:integer/int32; data:JobView; message:string; error:string; success:boolean; traceId:string |
| `ResultKnowledgeGraphResponse` | object | - | code:integer/int32; data:KnowledgeGraphResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultListAgentDefinition` | object | - | code:integer/int32; data:array<AgentDefinition>; message:string; error:string; success:boolean; traceId:string |
| `ResultListAgentVersionVO` | object | - | code:integer/int32; data:array<AgentVersionVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListAiApp` | object | - | code:integer/int32; data:array<AiApp>; message:string; error:string; success:boolean; traceId:string |
| `ResultListAiAppVersion` | object | - | code:integer/int32; data:array<AiAppVersion>; message:string; error:string; success:boolean; traceId:string |
| `ResultListAiModelResponse` | object | - | code:integer/int32; data:array<AiModelResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListAiModelVO` | object | - | code:integer/int32; data:array<AiModelVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListAiPlatformVO` | object | - | code:integer/int32; data:array<AiPlatformVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListAiRun` | object | - | code:integer/int32; data:array<AiRun>; message:string; error:string; success:boolean; traceId:string |
| `ResultListAiRunEvent` | object | - | code:integer/int32; data:array<AiRunEvent>; message:string; error:string; success:boolean; traceId:string |
| `ResultListAuthCodeOptionVO` | object | - | code:integer/int32; data:array<AuthCodeOptionVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListChapterResponse` | object | - | code:integer/int32; data:array<ChapterResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListCharacterAsset` | object | - | code:integer/int32; data:array<CharacterAsset>; message:string; error:string; success:boolean; traceId:string |
| `ResultListConversation` | object | - | code:integer/int32; data:array<Conversation>; message:string; error:string; success:boolean; traceId:string |
| `ResultListConversationMessage` | object | - | code:integer/int32; data:array<ConversationMessage>; message:string; error:string; success:boolean; traceId:string |
| `ResultListCourseResponse` | object | - | code:integer/int32; data:array<CourseResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListDailyTaskResponse` | object | - | code:integer/int32; data:array<DailyTaskResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListDictVO` | object | - | code:integer/int32; data:array<DictVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListDocumentRelationView` | object | - | code:integer/int32; data:array<DocumentRelationView>; message:string; error:string; success:boolean; traceId:string |
| `ResultListDocumentSummary` | object | - | code:integer/int32; data:array<DocumentSummary>; message:string; error:string; success:boolean; traceId:string |
| `ResultListEvalCase` | object | - | code:integer/int32; data:array<EvalCase>; message:string; error:string; success:boolean; traceId:string |
| `ResultListEvalResult` | object | - | code:integer/int32; data:array<EvalResult>; message:string; error:string; success:boolean; traceId:string |
| `ResultListExamResponse` | object | - | code:integer/int32; data:array<ExamResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListFileView` | object | - | code:integer/int32; data:array<FileView>; message:string; error:string; success:boolean; traceId:string |
| `ResultListGroupChatAsset` | object | - | code:integer/int32; data:array<GroupChatAsset>; message:string; error:string; success:boolean; traceId:string |
| `ResultListIdNameOptionVO` | object | - | code:integer/int32; data:array<IdNameOptionVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListKnowledgeRecommendResponse` | object | - | code:integer/int32; data:array<KnowledgeRecommendResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListKnowledgeResponse` | object | - | code:integer/int32; data:array<KnowledgeResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListLong` | object | - | code:integer/int32; data:array<integer/int64>; message:string; error:string; success:boolean; traceId:string |
| `ResultListLorebookAsset` | object | - | code:integer/int32; data:array<LorebookAsset>; message:string; error:string; success:boolean; traceId:string |
| `ResultListMapStringObject` | object | - | code:integer/int32; data:array<object>; message:string; error:string; success:boolean; traceId:string |
| `ResultListMcpToolDescriptor` | object | - | code:integer/int32; data:array<McpToolDescriptor>; message:string; error:string; success:boolean; traceId:string |
| `ResultListMemberView` | object | - | code:integer/int32; data:array<MemberView>; message:string; error:string; success:boolean; traceId:string |
| `ResultListMemoryEdge` | object | - | code:integer/int32; data:array<MemoryEdge>; message:string; error:string; success:boolean; traceId:string |
| `ResultListMenuVO` | object | - | code:integer/int32; data:array<MenuVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListModelProviderCapabilities` | object | - | code:integer/int32; data:array<ModelProviderCapabilities>; message:string; error:string; success:boolean; traceId:string |
| `ResultListModelRoutePolicy` | object | - | code:integer/int32; data:array<ModelRoutePolicy>; message:string; error:string; success:boolean; traceId:string |
| `ResultListNodeTypeMetaVO` | object | - | code:integer/int32; data:array<NodeTypeMetaVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListPersonaAsset` | object | - | code:integer/int32; data:array<PersonaAsset>; message:string; error:string; success:boolean; traceId:string |
| `ResultListPluginInfoVO` | object | - | code:integer/int32; data:array<PluginInfoVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListPluginMarketEntry` | object | - | code:integer/int32; data:array<PluginMarketEntry>; message:string; error:string; success:boolean; traceId:string |
| `ResultListPracticeQuestionResponse` | object | - | code:integer/int32; data:array<PracticeQuestionResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListPromptTemplate` | object | - | code:integer/int32; data:array<PromptTemplate>; message:string; error:string; success:boolean; traceId:string |
| `ResultListPromptTemplateVersion` | object | - | code:integer/int32; data:array<PromptTemplateVersion>; message:string; error:string; success:boolean; traceId:string |
| `ResultListQuestionRecommendResponse` | object | - | code:integer/int32; data:array<QuestionRecommendResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListQuestionResponse` | object | - | code:integer/int32; data:array<QuestionResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListRelationView` | object | - | code:integer/int32; data:array<RelationView>; message:string; error:string; success:boolean; traceId:string |
| `ResultListResourceRecommendResponse` | object | - | code:integer/int32; data:array<ResourceRecommendResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListResourceResponse` | object | - | code:integer/int32; data:array<ResourceResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListReviewTaskResponse` | object | - | code:integer/int32; data:array<ReviewTaskResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListRoleVO` | object | - | code:integer/int32; data:array<RoleVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListRouteMenuVO` | object | - | code:integer/int32; data:array<RouteMenuVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListSpaceView` | object | - | code:integer/int32; data:array<SpaceView>; message:string; error:string; success:boolean; traceId:string |
| `ResultListString` | object | - | code:integer/int32; data:array<string>; message:string; error:string; success:boolean; traceId:string |
| `ResultListStudyPlanResponse` | object | - | code:integer/int32; data:array<StudyPlanResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListStudyRecordResponse` | object | - | code:integer/int32; data:array<StudyRecordResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListSubjectResponse` | object | - | code:integer/int32; data:array<SubjectResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListTenantInfoVO` | object | - | code:integer/int32; data:array<TenantInfoVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListTenantVO` | object | - | code:integer/int32; data:array<TenantVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListTextbookResponse` | object | - | code:integer/int32; data:array<TextbookResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListTimezoneOptionVO` | object | - | code:integer/int32; data:array<TimezoneOptionVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListToolApproval` | object | - | code:integer/int32; data:array<ToolApproval>; message:string; error:string; success:boolean; traceId:string |
| `ResultListUserTenantAssignmentVO` | object | - | code:integer/int32; data:array<UserTenantAssignmentVO>; message:string; error:string; success:boolean; traceId:string |
| `ResultListVersionView` | object | - | code:integer/int32; data:array<VersionView>; message:string; error:string; success:boolean; traceId:string |
| `ResultListWeakPointResponse` | object | - | code:integer/int32; data:array<WeakPointResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListWrongPracticeResponse` | object | - | code:integer/int32; data:array<WrongPracticeResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultListWrongQuestionResponse` | object | - | code:integer/int32; data:array<WrongQuestionResponse>; message:string; error:string; success:boolean; traceId:string |
| `ResultLoginResponseVO` | object | - | code:integer/int32; data:LoginResponseVO; message:string; error:string; success:boolean; traceId:string |
| `ResultLong` | object | - | code:integer/int32; data:integer/int64; message:string; error:string; success:boolean; traceId:string |
| `ResultLorebookAsset` | object | - | code:integer/int32; data:LorebookAsset; message:string; error:string; success:boolean; traceId:string |
| `ResultMapLongString` | object | - | code:integer/int32; data:object; message:string; error:string; success:boolean; traceId:string |
| `ResultMapStringObject` | object | - | code:integer/int32; data:object; message:string; error:string; success:boolean; traceId:string |
| `ResultMapStringString` | object | - | code:integer/int32; data:object; message:string; error:string; success:boolean; traceId:string |
| `ResultMcpToolDescriptor` | object | - | code:integer/int32; data:McpToolDescriptor; message:string; error:string; success:boolean; traceId:string |
| `ResultMemoryEvent` | object | - | code:integer/int32; data:MemoryEvent; message:string; error:string; success:boolean; traceId:string |
| `ResultMemoryRetrievalResult` | object | - | code:integer/int32; data:MemoryRetrievalResult; message:string; error:string; success:boolean; traceId:string |
| `ResultMemoryRetrievalTrace` | object | - | code:integer/int32; data:MemoryRetrievalTrace; message:string; error:string; success:boolean; traceId:string |
| `ResultModelProviderCapabilities` | object | - | code:integer/int32; data:ModelProviderCapabilities; message:string; error:string; success:boolean; traceId:string |
| `ResultModelRoutePolicy` | object | - | code:integer/int32; data:ModelRoutePolicy; message:string; error:string; success:boolean; traceId:string |
| `ResultNodeTypeMetaVO` | object | - | code:integer/int32; data:NodeTypeMetaVO; message:string; error:string; success:boolean; traceId:string |
| `ResultObject` | object | - | code:integer/int32; data:-; message:string; error:string; success:boolean; traceId:string |
| `ResultOverviewResponse` | object | - | code:integer/int32; data:OverviewResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataAgentVO` | object | - | code:integer/int32; data:PageDataAgentVO; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataAiModelVO` | object | - | code:integer/int32; data:PageDataAiModelVO; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataAiPlatformVO` | object | - | code:integer/int32; data:PageDataAiPlatformVO; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataAuthCodeOptionVO` | object | - | code:integer/int32; data:PageDataAuthCodeOptionVO; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataCaseView` | object | - | code:integer/int32; data:PageDataCaseView; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataCourseResponse` | object | - | code:integer/int32; data:PageDataCourseResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataDictVO` | object | - | code:integer/int32; data:PageDataDictVO; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataDocumentView` | object | - | code:integer/int32; data:PageDataDocumentView; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataExamResponse` | object | - | code:integer/int32; data:PageDataExamResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataExamSummaryResponse` | object | - | code:integer/int32; data:PageDataExamSummaryResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataIntentDefVO` | object | - | code:integer/int32; data:PageDataIntentDefVO; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataJobView` | object | - | code:integer/int32; data:PageDataJobView; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataKnowledgeAuditResponse` | object | - | code:integer/int32; data:PageDataKnowledgeAuditResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataMenuVO` | object | - | code:integer/int32; data:PageDataMenuVO; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataPointView` | object | - | code:integer/int32; data:PageDataPointView; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataQuestionResponse` | object | - | code:integer/int32; data:PageDataQuestionResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataResourceResponse` | object | - | code:integer/int32; data:PageDataResourceResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataRoleVO` | object | - | code:integer/int32; data:PageDataRoleVO; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataSpaceView` | object | - | code:integer/int32; data:PageDataSpaceView; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataStudentResponse` | object | - | code:integer/int32; data:PageDataStudentResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataSubjectResponse` | object | - | code:integer/int32; data:PageDataSubjectResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataTenantVO` | object | - | code:integer/int32; data:PageDataTenantVO; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataTextbookResponse` | object | - | code:integer/int32; data:PageDataTextbookResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultPageDataUserVO` | object | - | code:integer/int32; data:PageDataUserVO; message:string; error:string; success:boolean; traceId:string |
| `ResultPersonaAsset` | object | - | code:integer/int32; data:PersonaAsset; message:string; error:string; success:boolean; traceId:string |
| `ResultPluginMarketEntry` | object | - | code:integer/int32; data:PluginMarketEntry; message:string; error:string; success:boolean; traceId:string |
| `ResultPointView` | object | - | code:integer/int32; data:PointView; message:string; error:string; success:boolean; traceId:string |
| `ResultPracticeCheckResponse` | object | - | code:integer/int32; data:PracticeCheckResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultPracticeQuestionResponse` | object | - | code:integer/int32; data:PracticeQuestionResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultPracticeSubmissionResponse` | object | - | code:integer/int32; data:PracticeSubmissionResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultPreview` | object | - | code:integer/int32; data:Preview; message:string; error:string; success:boolean; traceId:string |
| `ResultPromptDiff` | object | - | code:integer/int32; data:PromptDiff; message:string; error:string; success:boolean; traceId:string |
| `ResultPromptPreview` | object | - | code:integer/int32; data:PromptPreview; message:string; error:string; success:boolean; traceId:string |
| `ResultPromptTemplate` | object | - | code:integer/int32; data:PromptTemplate; message:string; error:string; success:boolean; traceId:string |
| `ResultPromptTemplateVersion` | object | - | code:integer/int32; data:PromptTemplateVersion; message:string; error:string; success:boolean; traceId:string |
| `ResultPromptTestRun` | object | - | code:integer/int32; data:PromptTestRun; message:string; error:string; success:boolean; traceId:string |
| `ResultProviderHealth` | object | - | code:integer/int32; data:ProviderHealth; message:string; error:string; success:boolean; traceId:string |
| `ResultQuestionResponse` | object | - | code:integer/int32; data:QuestionResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultResourceResponse` | object | - | code:integer/int32; data:ResourceResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultRestoreCheckResult` | object | - | code:integer/int32; data:RestoreCheckResult; message:string; error:string; success:boolean; traceId:string |
| `ResultReviewTaskResponse` | object | - | code:integer/int32; data:ReviewTaskResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultRoleVO` | object | - | code:integer/int32; data:RoleVO; message:string; error:string; success:boolean; traceId:string |
| `ResultRunResult` | object | - | code:integer/int32; data:RunResult; message:string; error:string; success:boolean; traceId:string |
| `ResultSearchResponse` | object | - | code:integer/int32; data:SearchResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultSetString` | object | - | code:integer/int32; data:array<string>; message:string; error:string; success:boolean; traceId:string |
| `ResultSpaceView` | object | - | code:integer/int32; data:SpaceView; message:string; error:string; success:boolean; traceId:string |
| `ResultString` | object | - | code:integer/int32; data:string; message:string; error:string; success:boolean; traceId:string |
| `ResultStudentResponse` | object | - | code:integer/int32; data:StudentResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultStudentTutorResponse` | object | - | code:integer/int32; data:StudentTutorResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultStudyPlanResponse` | object | - | code:integer/int32; data:StudyPlanResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultStudyRecordResponse` | object | - | code:integer/int32; data:StudyRecordResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultSubjectResponse` | object | - | code:integer/int32; data:SubjectResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultSwitchContextResponse` | object | - | code:integer/int32; data:SwitchContextResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultTenantVO` | object | - | code:integer/int32; data:TenantVO; message:string; error:string; success:boolean; traceId:string |
| `ResultTextbookResponse` | object | - | code:integer/int32; data:TextbookResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultToolApproval` | object | - | code:integer/int32; data:ToolApproval; message:string; error:string; success:boolean; traceId:string |
| `ResultTrendResponse` | object | - | code:integer/int32; data:TrendResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultTurnDecision` | object | - | code:integer/int32; data:TurnDecision; message:string; error:string; success:boolean; traceId:string |
| `ResultUploadResult` | object | - | code:integer/int32; data:UploadResult; message:string; error:string; success:boolean; traceId:string |
| `ResultUploadSession` | object | - | code:integer/int32; data:UploadSession; message:string; error:string; success:boolean; traceId:string |
| `ResultUserVO` | object | - | code:integer/int32; data:UserVO; message:string; error:string; success:boolean; traceId:string |
| `ResultValidateCaptchaResponse` | object | - | code:integer/int32; data:ValidateCaptchaResponse; message:string; error:string; success:boolean; traceId:string |
| `ResultVoid` | object | - | code:integer/int32; data:-; message:string; error:string; success:boolean; traceId:string |
| `ResultWrongQuestionResponse` | object | - | code:integer/int32; data:WrongQuestionResponse; message:string; error:string; success:boolean; traceId:string |
| `RetryRequest` | object | - | platform:string; model:string |
| `ReviewRequest` | object | knowledgeId, studentId | id:integer/int64; studentId*:integer/int64; knowledgeId*:integer/int64; status:integer/int32; reviewDate:string/date; reviewRound:integer/int32; resultScore:number/double; completedAt:string/date-time |
| `ReviewTaskResponse` | object | - | id:integer/int64; studentId:integer/int64; knowledgeId:integer/int64; knowledgeName:string; reviewRound:integer/int32; reviewDate:string; status:integer/int32; statusDesc:string; resultScore:number/double; completedAt:string/date-time |
| `RolePageRequest` | object | - | pageSize:integer/int32; pageNum:integer/int32; orderByColumn:string; isAsc:string; orderFields:array<OrderField>; filterConditions:array<FilterCondition>; name:string |
| `RoleRequest` | object | code, name, tenantId | code*:string; tenantId*:integer/int64; name*:string; status:string; remark:string; permissions:array<integer/int64> |
| `RoleVO` | object | - | id:integer/int64; tenantId:integer/int64; code:string; name:string; status:integer/int32; remark:string; delFlag:integer/int32; createTime:string/date-time; updateTime:string/date-time; permissions:array<integer/int64> |
| `RouteMenuVO` | object | - | id:integer/int64; pid:integer/int64; name:string; path:string; component:string; type:string; status:integer/int32; icon:string; redirect:string; meta:MetaVO; children:array<RouteMenuVO> |
| `RouteRequest` | object | - | name:string; orderedModels:array<string>; timeoutMs:integer/int32; fallbackOnError:boolean; maxTokens:integer/int64 |
| `RunRequest` | object | - | spaceId:integer/int64; topK:integer/int32 |
| `RunResult` | object | - | spaceId:integer/int64; caseCount:integer/int32; topK:integer/int32; recallAtK:number/double; mrr:number/double; citationAccuracy:number/double; cases:array<CaseResult> |
| `RuntimeStatus` | object | - | version:string; mode:string; pid:integer/int64; port:integer/int32; uptimeMillis:integer/int64; appHome:string; health:string; healthDetail:string; managed:boolean |
| `SearchRequest` | object | query, spaceId | spaceId*:integer/int64; query*:string; mode:string; topK:integer/int32; threshold:number/double; rerank:boolean |
| `SearchResponse` | object | - | spaceId:integer/int64; mode:string; hits:array<HybridHit> |
| `SecretChange` | object | - | action:string; value:string |
| `Section` | object | - | id:integer/int64; name:string; orderNo:integer/int32; durationMin:integer/int32 |
| `SendVerificationCodeRequest` | object | captchaCode, captchaKey, channel, recipient | channel*:string(EMAIL,SMS); recipient*:string; captchaKey*:string; captchaCode*:string |
| `ServerSentEventAiRunEvent` | - | - | - |
| `ServerSentEventMapStringObject` | - | - | - |
| `SessionResponse` | object | - | authenticated:boolean; csrfToken:string |
| `SetTimezoneRequest` | object | timezone | timezone*:string |
| `SourceRecord` | object | - | recordId:integer/int64; recordType:string; questionId:integer/int64; score:number/double; occurredAt:string/date-time |
| `SpaceView` | object | - | id:integer/int64; code:string; domainCode:string; name:string; description:string; accessMode:string; reviewMode:string; bindingMode:string; difficultyScaleId:integer/int64; embeddingProfile:string; rerankProfile:string; chunkStrategy:string; chunkSize:integer/int32; chunkOverlap:integer/int32; activeIndexVersion:integer/int64; status:integer/int32; createTime:string/date-time; updateTime:string/date-time |
| `StateGraphAgentState` | object | - | channels:object; stateSerializer:StateSerializerAgentState; stateFactory:AgentStateFactoryAgentState |
| `StateSerializerAgentState` | - | - | - |
| `StudentRequest` | object | grade, name, userId | id:integer/int64; name*:string; userId*:integer/int64; studentNo:string; grade*:integer/int32; gradeLevel:string; school:string; className:string; status:integer/int32 |
| `StudentResponse` | object | - | id:integer/int64; userId:integer/int64; studentNo:string; name:string; gender:integer/int32; grade:integer/int32; gradeLevel:string; school:string; className:string |
| `StudentTutorRequest` | object | - | knowledgeId:integer/int64; style:string; difficulty:integer/int32; count:integer/int32; targetDate:string; period:string |
| `StudentTutorResponse` | object | - | content:string; knowledgeId:integer/int64; knowledgeName:string; period:string; recordCount:integer/int32; averageScore:number/double; insufficientData:boolean; sources:array<SourceRecord> |
| `StudyPlanRequest` | object | studentId | id:integer/int64; studentId*:integer/int64; name:string; startDate:string/date; endDate:string/date; status:string |
| `StudyPlanResponse` | object | - | id:integer/int64; studentId:integer/int64; name:string; startDate:string; endDate:string; status:integer/int32; statusDesc:string; totalItems:integer/int32; completedItems:integer/int32; items:array<DailyTaskResponse> |
| `StudyRecordRequest` | object | knowledgeId, recordType, studentId | id:integer/int64; studentId*:integer/int64; knowledgeId*:integer/int64; recordType*:string; questionId:integer/int64; score:number/double; accuracy:number/double; durationSec:integer/int32 |
| `StudyRecordResponse` | object | - | id:integer/int64; studentId:integer/int64; knowledgeId:integer/int64; recordType:string; questionId:integer/int64; score:number/double; accuracy:number/double; durationSec:integer/int32; createTime:string/date-time |
| `SubjectRequest` | object | code, name | id:integer/int64; code*:string; name*:string; gradeLevel:string; icon:string; sortOrder:integer/int32; status:integer/int32 |
| `SubjectResponse` | object | - | id:integer/int64; code:string; name:string; gradeLevel:string; icon:string; sortOrder:integer/int32 |
| `SubmitExamRequest` | object | answers | answers*:array<ExamSubmissionAnswer> |
| `SwitchContextResponse` | object | - | userInfo:UserVO; tenants:array<TenantInfoVO> |
| `SwitchRoleRequest` | object | roleId | roleId*:integer/int64 |
| `SwitchTenantRequest` | object | tenantId | tenantId*:integer/int64 |
| `TenantContextVO` | object | - | tenantId:integer/int64; tenantName:string; roleCode:string |
| `TenantId` | object | - | value:integer/int64 |
| `TenantInfoVO` | object | - | id:integer/int64; code:string; name:string; pathName:string |
| `TenantPageRequest` | object | - | pageSize:integer/int32; pageNum:integer/int32; orderByColumn:string; isAsc:string; orderFields:array<OrderField>; filterConditions:array<FilterCondition>; name:string; code:string; status:integer/int32 |
| `TenantRequest` | object | code, name | parentId:integer/int64; code*:string; name*:string; contactName:string; contactPhone:string; address:string; domain:string; intro:string; order:integer/int32; leader:string; email:string; remark:string; status:string; menuIds:array<integer/int64>; authCodeIds:array<integer/int64>; adminRoleName:string; adminUsername:string; adminPassword:string |
| `TenantVO` | object | - | id:integer/int64; parentId:integer/int64; code:string; name:string; contactName:string; contactPhone:string; address:string; domain:string; intro:string; order:integer/int32; leader:string; phone:string; email:string; remark:string; status:integer/int32; createTime:string/date-time; updateTime:string/date-time; children:array<TenantVO> |
| `TestRequest` | object | - | requiredFeatures:array<string> |
| `TextbookRequest` | object | grade, name, publisher, subjectCode | id:integer/int64; name*:string; subjectCode*:string; grade*:integer/int32; publisher*:string; isbn:string; status:integer/int32 |
| `TextbookResponse` | object | - | id:integer/int64; name:string; subjectCode:string; grade:integer/int32; publisher:string; isbn:string |
| `TimezoneOptionVO` | object | - | label:string; value:string |
| `ToolApproval` | object | - | id:string; runId:string; tenantId:integer/int64; ownerUserId:integer/int64; toolName:string; argumentsRedacted:string; status:string(PENDING,APPROVED,CLAIMED,COMPLETED,NOT_EXECUTED,REJECTED,EXPIRED,COMPENSATING,COMPENSATED); createdAt:string/date-time; decidedAt:string/date-time; expiresAt:string/date-time |
| `TrendResponse` | object | - | dates:array<string>; values:array<number/double> |
| `TurnDecision` | object | - | exhausted:boolean; reason:string; participant:Participant; remainingTurns:integer/int32; remainingTokens:integer/int32 |
| `TurnRequest` | object | - | completedSpeakerIds:array<string>; requestedSpeakerId:string; consumedTokens:integer/int32 |
| `TurnRunRequest` | object | - | conversationId:string; content:string; platform:string; model:string; completedSpeakerIds:array<string>; requestedSpeakerId:string; consumedTokens:integer/int32 |
| `UpdateConversationRequest` | object | - | title:string; status:string |
| `UpdatePointRequest` | object | - | name:string; description:string; difficultyLevel:integer/int32; category:string; tags:string |
| `UpdateSpaceRequest` | object | - | name:string; description:string; domainCode:string; accessMode:string; reviewMode:string; bindingMode:string; difficultyScaleId:integer/int64; embeddingProfile:string; rerankProfile:string; chunkStrategy:string; chunkSize:integer/int32; chunkOverlap:integer/int32; status:integer/int32 |
| `UploadResult` | object | - | document:DocumentView; versionId:integer/int64; jobId:integer/int64; duplicate:boolean |
| `UploadSession` | object | - | sessionId:string; spaceId:integer/int64; fileName:string; size:integer/int64; totalChunks:integer/int32; uploadedChunks:array<integer/int32>; chunkSize:integer/int32 |
| `UserId` | object | - | value:integer/int64 |
| `UserPageRequest` | object | - | pageSize:integer/int32; pageNum:integer/int32; orderByColumn:string; isAsc:string; orderFields:array<OrderField>; filterConditions:array<FilterCondition>; username:string |
| `UserRequest` | object | tenantId, username | username*:string; password:string; nickName:string; email:string; emailVerified:boolean; phone:string; gender:string; avatar:string; address:string; status:string; remark:string; roleIds:array<integer/int64>; tenantId*:integer/int64; postIds:array<integer/int64> |
| `UserTenantAssignmentVO` | object | - | tenantId:integer/int64; tenantName:string; roleId:integer/int64; roleName:string; roleCode:string |
| `UserTenantRoleRequest` | object | roleId, tenantId | tenantId*:integer/int64; roleId*:integer/int64 |
| `UserVO` | object | - | id:integer/int64; username:string; status:string; delFlag:integer/int32; createTime:string/date-time; updateTime:string/date-time; nickName:string; gender:string; avatar:string; address:string; email:string; emailVerified:boolean; phone:string; remark:string; roles:array<RoleVO>; roleIds:array<integer/int64>; currentRole:RoleVO; extInfo:string; tenants:array<TenantInfoVO>; subTenants:array<TenantContextVO>; currentTenantId:integer/int64; homeTenantId:integer/int64; switchMode:string |
| `ValidateCaptchaRequest` | object | - | key:string; code:string |
| `ValidateCaptchaResponse` | object | - | success:boolean; message:string |
| `ValidationResponse` | object | - | valid:boolean; issues:array<string> |
| `VersionRequest` | object | versionNumber | versionNumber*:string; description:string; copyFromVersionId:integer/int64 |
| `VersionView` | object | - | id:integer/int64; documentId:integer/int64; spaceId:integer/int64; versionNo:integer/int32; title:string; lifecycleStatus:string; parseStatus:string; objectKey:string; mimeType:string; fileSize:integer/int64; checksum:string; modelProfile:string; publishedAt:string/date-time; createTime:string/date-time |
| `WeakPointResponse` | object | - | knowledgeId:integer/int64; knowledgeName:string; mastery:number/double |
| `WrongPracticeResponse` | object | - | id:integer/int64; questionId:integer/int64; title:string; lastAnswer:string; correctTimes:integer/int32 |
| `WrongQuestionRequest` | object | questionId, studentId | id:integer/int64; studentId*:integer/int64; questionId*:integer/int64; knowledgeId:integer/int64; studentAnswer:string; correctTimes:integer/int32; status:integer/int32 |
| `WrongQuestionResponse` | object | - | id:integer/int64; studentId:integer/int64; questionId:integer/int64; knowledgeId:integer/int64; questionTitle:string; studentAnswer:string; correctAnswer:string; correctTimes:integer/int32 |

## 维护与验证

```powershell
python scripts/docs/generate_reference_docs.py --openapi-url http://127.0.0.1:9000/v3/api-docs
```

生成后应运行前端 `pnpm run test:contract`，确保前端方法与路径仍被该 OpenAPI 契约覆盖。
