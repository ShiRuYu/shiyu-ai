# shiyu-tooling-implementation

## 模块职责

工具与插件实现：MCP 工具注册、插件加载/沙箱/签名校验、插件市场（含内置教育计算器）。

## 依赖

- 内部模块：shiyu-tooling-contract、shiyu-common-foundation、shiyu-common-web
- 外部关键依赖：Sa-Token、Caffeine、Spring JDBC/Web
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`ToolServiceImpl`、`McpToolRegistry`、`PluginManager`、`PluginMarketService`、`PluginController`、`EduCalculatorPlugin`

## 相关文档

- [项目根 README](../../../../README.md)
- [项目文档 docs](../../../../docs/)
