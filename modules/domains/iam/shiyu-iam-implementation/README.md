# shiyu-iam-implementation

## 模块职责

身份与权限实现：用户/角色/菜单/租户、登录注册、验证码、字典、时区。

## 依赖

- 内部模块：shiyu-iam-contract、shiyu-knowledge-contract、shiyu-shared-kernel、shiyu-common-web、shiyu-common-foundation、shiyu-common-mybatis
- 外部关键依赖：Sa-Token、Caffeine、Spring Web
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`AuthService`、`UserService`、`RoleService`、`MenuService`、`TenantService`、`CaptchaService`、`VerificationCodeService`

## 相关文档

- [项目根 README](../../../../README.md)
- [项目文档 docs](../../../../docs/)
