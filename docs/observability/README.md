# 可观测性（Micrometer / Prometheus / OpenTelemetry / Actuator）

版本：均由 Spring Boot 4.2.1 BOM 管理（`micrometer-core`、`micrometer-registry-prometheus`、`opentelemetry-api`、`spring-boot-starter-actuator`、`spring-boot-starter-opentelemetry`，无单独版本属性）

## 作用

可观测性三支柱：指标（Metrics，聚合数值看趋势与告警）、链路追踪（Tracing，一次请求跨组件的调用树）、日志（本项目用 Log4j2 + MDC traceId，见 spring-boot 文档）。Micrometer 是指标门面（类似日志的 SLF4J）：代码只打 `Counter/Timer/Gauge`，后端可换 Prometheus、OTLP 等注册表。Prometheus 是时序监控系统，主动抓取 `/actuator/prometheus` 暴露的文本指标。OpenTelemetry 是厂商中立的追踪/指标标准与 API，`@Observed`/Observation API 一次埋点同时产指标与 span。Spring Boot Actuator 提供健康检查、指标、环境等运维端点。

## 怎么使用

- 打指标：注入 `MeterRegistry`，`registry.counter("name", "tag", value).increment()`、`Timer` 记录耗时、`Gauge` 绑队列长度等瞬时值；标签基数要克制（勿放用户 ID）。
- 暴露抓取：引入 `micrometer-registry-prometheus` + Actuator，`management.endpoints.web.exposure.include=health,info,metrics,prometheus`，Prometheus 定时抓 `/actuator/prometheus`。
- 追踪：`management.tracing.sampling.probability` 控制采样率；Observation API 或自动装配为 HTTP/DB 调用建 span，上下文经线程传递需显式装饰异步任务。
- 健康检查：`/actuator/health` 聚合 DB、磁盘等指示器，供负载均衡/容器探针使用；详情按授权显示防信息泄露。

## 项目中哪里引用

- 依赖：`shiyu-ai-bootstrap/pom.xml` 直接引入 `micrometer-core` 与 `opentelemetry-api`；Maven profile `observability` 额外引入 `spring-boot-starter-actuator`、`spring-boot-starter-opentelemetry`、`micrometer-registry-prometheus`（不打包默认不带）。`shiyu-common-thread`、`shiyu-runtime-console` 亦引入 `micrometer-core`（前者另有 `opentelemetry-api`）。
- 线程池指标与上下文：`common/thread/metrics/MicrometerExecutorBinder.java`（线程池队列/活跃数绑 Gauge）、`common/thread/otel/OtelTaskDecorator.java`（异步任务传递 OTel 上下文）、`config/ThreadingAutoConfiguration.java` 装配。
- 运行时控制台：`runtimeconsole/metrics/ConsoleHttpMetrics.java`、`ConsoleMetricsSampler.java` 采样 HTTP 与运行指标供控制台展示；`auth/ConsoleAccessFilter.java`、`config/RuntimeConsoleAutoConfiguration.java` 参与装配与访问控制。控制台默认开启，`SHIYU_CONSOLE_ENABLED=false` 关闭（prod 默认关闭）。
- 配置开关：`application-observability.yml` 仅在 profile `observability` 激活——暴露 `health,info,metrics,prometheus` 端点，health 详情 `when-authorized`，追踪采样率 1.0，Prometheus 导出开启，OTLP 指标导出关闭，`http.server.requests` 开百分位直方图，观测统一打 `application=shiyu-ai` 标签。默认 profile 不激活此文件，端点不暴露。

## 起到的功能

1. **默认零暴露、按需开启**：不带 observability profile 时无 Actuator/Prometheus 端点，减少攻击面；生产监控时以 profile+构建开关整体启用。
2. **指标可抓取告警**：HTTP 请求量/耗时直方图、线程池饱和度等经 Prometheus 抓取，支撑容量与异常告警（如节点池队列堆积）。
3. **全链路追踪**：OpenTelemetry span 串起请求→Agent 节点→模型调用，异步线程经 OtelTaskDecorator 不断链，定位慢调用与失败环节；与日志 MDC traceId 互查。
4. **健康探针**：`/actuator/health` 供容器/网关探活，详情仅授权可见。
5. **控制台实时指标**：runtime-console 采样展示运行状态，运维不依赖外部监控也能看 HTTP 与线程池情况。
