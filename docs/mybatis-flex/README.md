# MyBatis-Flex

版本：1.11.8（根 `pom.xml` 的 `mybatis-flex.version`，底层 MyBatis 3.5.20）

## 作用

MyBatis 增强框架：免写 SQL 的单表 CRUD、QueryWrapper 条件构造、分页、逻辑删除、多租户、字段填充/监听。核心概念：`BaseMapper<T>`（通用 Mapper）、`@Table` / `@Id` / `@Column` 实体注解、`QueryWrapper` / `QueryChain`（链式查询）、`TenantFactory` + `TenantManager`（自动拼接租户条件）、`InsertListener` / `UpdateListener`（审计字段填充）、多数据源与 `TransactionalManager`。

## 怎么使用

- 实体：`@Table("sys_user")` + `@Id(keyType = KeyType.Auto)`，逻辑删除字段加 `@Column(isLogicDelete = true)`。
- Mapper：`interface UserMapper extends BaseMapper<User>`，直接用 insert/update/delete/selectOneById/paginate。
- 查询：`QueryWrapper.create().where(USER.TENANT_ID.eq(tid)).and(...)`（APT 生成表定义类），或 `QueryChain.of(mapper).where(...).list()`。
- 多租户：实现 `TenantFactory` 返回当前租户 id 数组，框架自动给带 tenant 列的表拼条件；`TenantManager.withoutTenantCondition(...)` 临时跳过（跨租户读需显式调用）。
- 监听：`@InsertListener` 填 createdAt/createdBy，`@UpdateListener` 填 updatedAt。

## 项目中哪里引用

- `shiyu-common-mybatis`：基础设施层——`TenantFlexConfig` / `ContextTenantFactory`（租户条件注入）、`TenantConsistencyListener`（写入租户一致性校验）、`AuditFieldListener`、`BaseMapperFlex`、`TenantEntity` / `ScopeTenantEntity`、`FlexAwareDataSourceTransactionManager`（与 JdbcTemplate 共用连接）、`AgentDataSourceConfiguration`（数据源/连接池）。
- 各域 implementation 的 persistence 层：education 71 个文件、knowledge 42、iam 35、agent 20、model 7、governance 2 直接引用 `com.mybatisflex`（实体、Mapper、QueryWrapper）。
- conversation / memory / tooling 域主要走 JdbcTemplate 仓储，与 Flex 共用同一事务管理器。

## 起到的功能

1. **租户隔离的执行层**：共享库共享表 + `tenant_id`，查询自动拼租户条件、写入校验租户一致性；无租户上下文时 fail-closed 拒绝执行，跨租户读必须显式走无条件入口。
2. **单表 CRUD 与分页**：用户/角色/菜单/租户、Agent 定义与版本、知识空间/文档、教育课程/题库/考试等实体的持久化，分页上限统一收口（pageSize 最大 100）。
3. **逻辑删除与审计字段**：删除走逻辑标记，创建/更新人时间自动填充。
4. **多数据库方言**：同一套 Mapper 跑 H2（MySQL 模式）/ MySQL / PostgreSQL，方言差异由框架处理。
