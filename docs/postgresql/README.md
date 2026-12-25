# PostgreSQL

版本：JDBC 驱动 42.7.15（根 `pom.xml` 的 `postgresql.version`）。数据库三选一总览见 [../database/README.md](../database/README.md)。

## 作用

PostgreSQL 是开源关系数据库：完整事务（MVCC）、强类型与约束、JSONB、全文检索、丰富的扩展生态。pgvector 是其向量扩展：新增 `vector` 类型与近似索引（HNSW/IVFFlat），可在一个库里同时存业务数据与 embedding 向量并做相似度检索（余弦/内积/L2 距离算子）。相比嵌入式 H2，PostgreSQL 面向多实例、并发写与长期运行的生产部署；相比 MySQL，本项目额外用它承载 pgvector 向量后端与 postgres-outbox 事件投递。

## 怎么使用

- 连接：`jdbc:postgresql://host:5432/dbname` + 用户名/密码，连接池用 HikariCP；驱动类 `org.postgresql.Driver`。
- pgvector：库内执行 `CREATE EXTENSION vector;` 后建 `embedding vector(512)` 列，检索用 `ORDER BY embedding <=> ? LIMIT k`（`<=>` 为余弦距离），数据量大时建 HNSW 索引 `CREATE INDEX ... USING hnsw (embedding vector_cosine_ops)`。
- 事务与并发：默认 Read Committed；唯一约束冲突会使当前事务进入 aborted 状态，需回滚后重试（与 MySQL 行为不同，代码需留意）。
- 运维：备份用 `pg_dump`/PITR；连接数有限，多实例部署通常配 PgBouncer。

## 项目中哪里引用

- 依赖：根 `pom.xml` dependencyManagement 管理 `org.postgresql:postgresql` 42.7.15；测试用 Testcontainers PostgreSQL。
- 配置：`application-postgresql.yml`（profile `postgresql` 激活，`shiyu.infrastructure.database.provider=postgresql`，数据源 `SHIYU_DB_URL` 默认 `jdbc:postgresql://localhost:5433/postgres`，账号 `SHIYU_DB_USERNAME`、密码必须由 `SHIYU_DB_PASSWORD` 注入无默认值）；`application-external-infra.yml` 亦以 postgresql 为默认外部库。默认 profile 仍是 H2（`application-h2.yml` 在 `h2 & !mysql & !postgresql` 时激活）。
- 向量后端：`modules/infrastructure/shiyu-common-vector` 的 `implementation/PgVectorStore.java`（JdbcTemplate 访问，`vector_namespace` 列做租户/空间隔离），由 `config/VectorStoreAutoConfiguration.java`、`factory/VectorStoreFactory.java` 按 `shiyu.vector-store.type=pgvector`（环境变量 `SHIYU_VECTOR_STORE_TYPE`，默认 `jvector`）装配；维度默认 512。
- 事件：`shiyu-common-event` 的 postgres-outbox provider（`shiyu.infrastructure.event.provider=postgres-outbox`）以 PG 表作事务发件箱。
- 种子/基线：启动时幂等执行 schema+seed 脚本复用已有数据；PostgreSQL 基线脚本由 `scripts/database/generate-postgresql-baseline.py` 生成。

## 起到的功能

1. **生产主库选项**：与 H2（默认零依赖）、MySQL（驱动 26.10.0，要求 Server 8.4+）三选一，同一套 MyBatis-Flex 代码与种子脚本切换；多实例/长期运行部署选 PostgreSQL。
2. **向量检索后端**：`SHIYU_VECTOR_STORE_TYPE=pgvector` 时知识库与记忆的 embedding 存入 PG 向量列，检索与业务数据同库同事务边界，免维护独立向量服务；默认仍是本地 JVector。
3. **事务发件箱**：postgres-outbox 模式下领域事件随业务事务落表再异步投递，保证「业务提交则事件不丢」，无需引入 Kafka。
4. **数据隔离**：业务表 `tenant_id` 条件注入 + 向量表 `vector_namespace` 命名空间，租户与知识空间在同一库内隔离。
