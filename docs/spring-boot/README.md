# Spring Boot

版本：4.2.1（根 `pom.xml` 的 `spring-boot.version`，Java 21）。注：根 pom 还引入了 Spring AI BOM 2.1.1，但当前无模块使用 spring-ai 构件，模型层实际走 LangChain4j。

## 作用

Spring 的快速开发框架：自动配置（AutoConfiguration 按类路径/属性装配 Bean）、起步依赖、内嵌 Web 服务器、外部化配置（application.yml + 环境变量 + profile）、Actuator 观测、测试切片。核心概念：`@SpringBootApplication` 启动类、`@ConditionalOnProperty` 等条件装配、`EnvironmentPostProcessor` 在上下文创建前加工配置。

## 怎么使用

- 启动：`SpringApplication.run(App.class, args)`，`--spring.profiles.active=prod,h2` 选 profile，`--key=value` 覆盖配置。
- 配置：`application.yml` + `application-{profile}.yml`，`${ENV:default}` 占位读环境变量；`@ConfigurationProperties` 绑定类型安全配置。
- 模块化：各模块提供 AutoConfiguration + `META-INF/spring/...AutoConfiguration.imports` 注册，条件注解控制开关。
- Web：`@RestController` + 拦截器/过滤器链；SSE 用 `SseEmitter`/Flux；WebSocket 独立注册。
- 事务：`@Transactional` 声明式事务，事务管理器可替换。

## 项目中哪里引用

全模块使用，要点：

- `shiyu-ai-bootstrap`：唯一启动模块，`ShiyuBootstrapApplication`；`application.yml` 及 `h2/mysql/postgresql/prod/windows/external-infra/observability` 等 profile；AppHomeEnvironmentPostProcessor 解析 `APP_HOME`。
- 各 implementation / infrastructure 模块：AutoConfiguration 条件装配（如 education 模块开关 `shiyu.modules.education.enabled`、基础设施 provider 切换）。
- `shiyu-ai-web`：拦截器链（Sa-Token 鉴权、UserContext、审计、业务模块访问）、OpenApiConfig（springdoc 3.3.0）。
- `shiyu-platform-composition`：跨域集成与数据库初始化装配。
- `shiyu-runtime-console`：运行时控制台，默认开启（`SHIYU_CONSOLE_ENABLED=false` 关闭，prod 默认关闭）。
- `shiyu-common-mybatis`：`FlexAwareDataSourceTransactionManager` 让 MyBatis-Flex 与 JdbcTemplate 共用连接事务。

## 起到的功能

1. **单体多模块装配**：30 个产品模块组装为一个可执行 jar，模块开关与 provider 条件决定实际启用的能力。
2. **外部化配置与部署形态**：同一 jar 以 profile + 环境变量切换 H2/MySQL/PostgreSQL、本地/S3 存储、in-process/Kafka 事件、Redis 开关，支撑本地、魔搭单容器等部署。
3. **Web 层骨架**：REST 接口、SSE 流式、WebSocket 用量推送、统一异常与响应包装、参数校验。
4. **事务与异步**：声明式事务边界、线程池与上下文传播、定时任务（保留清理、索引重建、考试过期等 worker）。
5. **可观测**：Actuator、结构化日志、Trace/审计落库。
