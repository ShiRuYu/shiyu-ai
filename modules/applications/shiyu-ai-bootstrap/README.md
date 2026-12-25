# shiyu-ai-bootstrap

## 模块职责

应用启动入口：Spring Boot 主类、启动监听、嵌入式数据目录锁、日志保留清理。

## 依赖

- 内部模块：shiyu-platform-composition、shiyu-education-implementation、shiyu-governance-implementation、shiyu-ai-web、shiyu-runtime-console
- 外部关键依赖：Spring Boot、Actuator、Micrometer/OpenTelemetry、springdoc-openapi、H2/PostgreSQL/MySQL 驱动
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`ShiyuBootstrapApplication`（唯一启动入口）、`ApplicationStartupListener`、`EmbeddedDataDirectoryLock`、`LogRetentionService`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
