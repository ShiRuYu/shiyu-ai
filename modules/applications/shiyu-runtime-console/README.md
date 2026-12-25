# shiyu-runtime-console

## 模块职责

本地运行控制台：配置查看/修改、日志尾随、指标、生命周期管理与启动器，静态页面随模块打包。

## 依赖

- 内部模块：shiyu-common-web、shiyu-common-foundation（HashUtils/AesGcmCipher/异常基类；launcher 独立进程不依赖 foundation，只用 JDK）
- 外部关键依赖：Spring Boot Web、Micrometer、Log4j2、JNA
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`RuntimeConsoleController`、`ConfigConsoleController`、`ConsoleSessionController`、`RuntimeLifecycleController`、`LogTailService`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
