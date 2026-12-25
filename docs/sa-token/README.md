# Sa-Token

版本：1.46.0（根 `pom.xml` 的 `sa-token.version`，经 `sa-token-bom` 管理）

## 作用

轻量 Java 权限认证框架：登录认证、权限/角色校验、Session、踢人下线、Token 续期。核心概念：`StpUtil`（登录/登出/查当前账号）、`@SaCheckLogin` / `@SaCheckPermission` 注解鉴权、`StpInterface`（框架回调业务方查权限/角色列表）、`SaInterceptor` / `SaServletFilter`（拦截未登录请求）、`SaTokenDao`（Token/Session 存储抽象，可接 Redis 或自定义持久化）。

## 怎么使用

- 登录：校验凭证后 `StpUtil.login(userId, SaLoginParameter)` 发 Token，前端请求头带 Token。
- 鉴权：Controller 方法加 `@SaCheckPermission("system:user:list")`，或代码里 `StpUtil.checkPermission(...)`；未登录抛 `NotLoginException`。
- 权限来源：实现 `StpInterface.getPermissionList(loginId, loginType)` / `getRoleList(...)` 返回该账号权限码。
- Session：`StpUtil.getSession()` 存登录态附带数据（如当前租户）；多终端用 `SaTerminalInfo` 区分。
- 存储：默认内存，生产实现 `SaTokenDao` 接口落 Redis/DB。

## 项目中哪里引用

- `shiyu-iam-implementation`：登录/注册/改密、权限与角色查询（StpInterface 实现）、`infrastructure/auth/SaTokenDaoImpl.java`（Token/Session 持久化，Caffeine 缓存 + DB）。
- `shiyu-ai-web`：`SaInterceptorConfig` 注册拦截器，`UserContextInterceptor` 在鉴权后组装用户/租户上下文，SaTokenExceptionHandler 统一 401/403 响应。
- 各域 implementation 与 education：Controller 上 `@SaCheckPermission`（全仓 50 处引用）做接口级权限码校验；`SaSession` 存当前租户等登录态。
- `shiyu-common-storage`：文件接口登录校验。

## 起到的功能

1. **登录态**：账号密码登录、Token 发放/续期/注销、强制改密拦截、会话持久化（重启不丢登录态取决于 Dao 存储）。
2. **接口级授权**：权限码注解覆盖用户/角色/菜单/租户、Agent、知识、教育等管理接口，无权限返回 403。
3. **租户上下文载体**：当前租户存 Session，租户切换改 Session 并刷新菜单/权限，请求拦截器据此建立 TenantScope。
4. **角色切换**：在已分配角色间切换，权限列表随之重算。
