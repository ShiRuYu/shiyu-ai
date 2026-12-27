# 数据库（H2 / PostgreSQL / MySQL）


PostgreSQL 专篇（pgvector、outbox、profile）见 [../postgresql/README.md](../postgresql/README.md)。
版本：H2 2.6.260、PostgreSQL JDBC 42.7.15、MySQL Connector/J 26.10.0（根 `pom.xml`）。注意 MySQL 驱动 26.10.0 要求 MySQL Server 8.4+；8.0 需把驱动降回 9.7.0。

## 作用

关系型数据库存全部业务事实：用户/租户/权限、Agent 定义与版本、执行与检查点、会话与消息、知识元数据、教育数据、用量与审计。三种形态：H2 嵌入式文件库（零安装单机）、PostgreSQL（生产，可带 pgvector）、MySQL（存量环境兼容）。

## 怎么使用

- 选库靠 profile + 环境变量：`--spring.profiles.active=prod,h2`（默认）、`postgresql`、`mysql`；外部库用 `SHIYU_DB_URL` / `SHIYU_DB_USERNAME` / `SHIYU_DB_PASSWORD`（密码无默认值，必须环境变量提供）。
- H2 数据文件在 `${app.home}/data/db/shiyudb`，`APP_HOME` 指定持久化目录；连接串带 `MODE=MySQL;WRITE_DELAY=0;FILE_LOCK=FS;REUSE_SPACE=FALSE;AUTO_COMPACT_FILL_RATE=0`（同步落盘、只追加写，防网络文件系统损坏 MVStore），连接池由 `SHIYU_H2_POOL_SIZE` 控制。
- H2 控制台默认开启（路径 `/h2`，仅本机），`SHIYU_H2_CONSOLE_ENABLED=false` 关闭；prod profile 默认关闭。
- 初始化：启动时幂等执行 schema + seed + augment 脚本（无版本检测）；已有数据复用、用户改过的种子值不覆盖、被删种子行重启恢复；老数据不兼容时报错提示手动删旧库。

## 项目中哪里引用

- `shiyu-ai-bootstrap` 的 `application-h2.yml` / `application-postgresql.yml` / `application-mysql.yml` / `application-external-infra.yml`：数据源与 provider 配置。
- `shiyu-platform-composition` 的 `database/DatabaseInitializer.java`、`BaselineUpdateRegistry.java`：建表、种子、增量 augment 脚本注册与执行。
- `shiyu-common-mybatis`：数据源装配、Hikari 连接池、Flex/Jdbc 共用连接事务管理器。
- 各域 persistence 层：MyBatis-Flex Mapper 与 JdbcTemplate 仓储共用同一数据源。

## 起到的功能

1. **单机零依赖形态**：H2 让本地开发与魔搭单容器部署开箱即用，数据随 `APP_HOME` 持久化。
2. **生产形态**：PostgreSQL 承载多实例与 pgvector 向量存储；MySQL 兼容既有环境。
3. **检查点与状态事实源**：Agent 暂停/审批检查点、执行状态、会话消息都落库，进程重启后可恢复。
4. **种子数据**：默认租户/角色/菜单、种子 Agent/App、教育演示空间、内置插件等随启动幂等写入。
