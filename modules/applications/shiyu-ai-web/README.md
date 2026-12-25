# shiyu-ai-web

## 模块职责

Web 层装配：Sa-Token 拦截与权限提供、MVC/过滤器/资源/OpenAPI 配置、审计操作人注入。

## 依赖

- 内部模块：shiyu-common-foundation、shiyu-shared-kernel、shiyu-common-web、shiyu-common-mybatis、shiyu-iam-contract、shiyu-iam-implementation、shiyu-agent-implementation
- 外部关键依赖：Spring WebSocket、MyBatis、Jakarta Servlet
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`SaTokenConfig`、`SaInterceptorConfig`、`SaPermissionProvider`、`AgentWebMvcConfig`、`OpenApiConfig`、`AuditOperatorConfig`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
