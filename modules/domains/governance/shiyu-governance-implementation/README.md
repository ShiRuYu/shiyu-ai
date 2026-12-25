# shiyu-governance-implementation

## 模块职责

治理实现：用量记录与统计、计费价格、用量 WebSocket 实时推送。

## 依赖

- 内部模块：shiyu-governance-contract、shiyu-iam-contract、shiyu-common-foundation、shiyu-common-web、shiyu-common-mybatis、shiyu-common-event、shiyu-common-event-kafka（optional）、shiyu-model-contract
- 外部关键依赖：Spring WebSocket、Kafka、Sa-Token
- 版本统一由根 POM 管理，详见本目录 `pom.xml`。

## 对外接口 / 关键类

`UsageService`、`UsageRecordService`、`PlatformUsageService`、`BillingPriceProvider`、`UsageController`、`UsageWebSocketService`

## 相关文档

- [项目根 README](../../../../README.md)
- [项目文档 docs](../../../../docs/)
