# shiyu-common-foundation

## 模块职责

通用基础：异步配置、校验、字典、JSON/工具集等跨域基础能力。

## 依赖

- 内部模块：shiyu-shared-kernel
- 外部关键依赖：Spring Tx/JDBC/Validation、Jackson、MapStruct-Plus、Hutool、Caffeine、Spring Security Crypto
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`AsyncConfig`、`ShiYuConfig`、`ValidatorConfig`、`DictService`、`BaseBizException`/`ServiceException`（业务异常分支）、`HashUtils`（SHA-256）、`AesGcmCipher`（AES-GCM）

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
