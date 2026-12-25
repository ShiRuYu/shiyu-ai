# shiyu-common-web

## 模块职责

Web 通用基础：统一响应、全局异常、XSS 过滤、客户端 IP、公开路径贡献。

## 依赖

- 内部模块：shiyu-common-foundation、shiyu-shared-kernel
- 外部关键依赖：Spring WebMVC、springdoc-openapi、Jsoup
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`ResultResponseAdvice`、`ShiYuDefaultExceptionHandler`、`XssFilter`、`WebPublicPathContributor`、`ClientIpResolver`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
