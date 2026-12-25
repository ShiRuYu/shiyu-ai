# shiyu-common-mybatis

## 模块职责

持久层基础：数据源、MyBatis-Flex 配置与租户条件注入。

## 依赖

- 内部模块：shiyu-shared-kernel、shiyu-common-foundation
- 外部关键依赖：MyBatis-Flex、HikariCP、P6Spy、H2
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`DataSourceConfig`、`MybatisConfig`、`TenantFlexConfig`

## 相关文档

- [项目根 README](../../../README.md)
- [项目文档 docs](../../../docs/)
