package com.shiyu.ai.composition.database;

import com.shiyu.ai.common.mybatis.config.DatabaseInfrastructureProperties;
import com.shiyu.ai.common.foundation.database.DatabaseBaselineContributor;

import jakarta.annotation.PostConstruct;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.sql.DataSource;

/**
 * 数据库基线初始化门面：启动时按数据库产品名把初始化工作分派给各方言的流程类。
 *
 * <p>此前这个类 800 行，把资源清单、标记读写、schema 校验、H2/PostgreSQL/外部库三套流程、
 * 幂等增补与迁移判断全混在一起。现在职责已拆分：
 *
 * <ul>
 *   <li>{@link BaselineResourceCatalog}——schema/seed 脚本清单与期望表清单；
 *   <li>{@link BaselineMarkerStore}——基线版本标记的读写；
 *   <li>{@link BaselineSchemaValidator}——表与关键列的校验；
 *   <li>{@link BaselineUpdateRegistry}——增补脚本的唯一清单（H2 与 PostgreSQL 共用）；
 *   <li>{@link BaselineMigrationRegistry}/{@link DatabaseMigrationRunner}——旧版本基线的增量迁移链；
 *   <li>{@link H2BaselineInitializer}/{@link PostgresqlBaselineInstaller}/{@link
 *       ExternalDatabaseValidator}——三套方言流程。
 * </ul>
 *
 * <p>{@code schemaResources()}/{@code seedResources()}/{@code expectedTables()}
 * 保持包级可见且可重写：测试用匿名子类重写它们来模拟初始化失败。
 */
@Component
public class DatabaseInitializer {

    /** 当前基线版本；标记表里的版本号低于它时按迁移注册表升级，高于它时拒绝启动。 */
    static final String BASELINE_VERSION = "4";
    /** 种子档案；与标记表里的档案不一致时无法迁移，只能手动处理。 */
    static final String SEED_PROFILE = "system-ai";
    /** 基线标记表名。 */
    static final String BASELINE_TABLE = "COMMON_SCHEMA_BASELINE";

    private final Map<String, DataSource> dataSources;
    private final DatabaseInfrastructureProperties databaseProperties;
    private final List<DatabaseBaselineContributor> contributors;
    private final BaselineInstallContext context;

    public DatabaseInitializer(
            Map<String, DataSource> dataSources, ApplicationContext applicationContext) {
        this(
                dataSources,
                applicationContext,
                new DatabaseInfrastructureProperties(),
                List.of());
    }

    public DatabaseInitializer(
            Map<String, DataSource> dataSources,
            ApplicationContext applicationContext,
            DatabaseInfrastructureProperties databaseProperties) {
        this(dataSources, applicationContext, databaseProperties, List.of());
    }

    @Autowired
    public DatabaseInitializer(
            Map<String, DataSource> dataSources,
            ApplicationContext applicationContext,
            DatabaseInfrastructureProperties databaseProperties,
            List<DatabaseBaselineContributor> contributors) {
        this.dataSources = dataSources;
        this.databaseProperties = databaseProperties;
        this.contributors = contributors == null ? List.of() : List.copyOf(contributors);
        PathMatchingResourcePatternResolver resourceResolver =
                new PathMatchingResourcePatternResolver(applicationContext);
        BaselineResourceCatalog catalog = new BaselineResourceCatalog();
        BaselineMarkerStore markerStore = new BaselineMarkerStore(BASELINE_TABLE);
        this.context =
                new BaselineInstallContext(
                        resourceResolver,
                        this.contributors,
                        databaseProperties,
                        catalog,
                        markerStore,
                        new BaselineSchemaValidator(),
                        new DatabaseMigrationRunner(markerStore),
                        this::schemaResources,
                        this::seedResources,
                        this::expectedTables);
    }

    /** 启动时初始化或校验数据库基线；按数据库产品名分派给对应的方言流程。 */
    @PostConstruct
    public void initialize() {
        DataSource dataSource = resolveDataSource();
        try (Connection connection = dataSource.getConnection()) {
            databaseProperties.validate();
            String productName = connection.getMetaData().getDatabaseProductName();
            validateProvider(productName);
            if (productName.toLowerCase(Locale.ROOT).contains("postgresql")) {
                new PostgresqlBaselineInstaller(context).initialize(connection);
                return;
            }
            if (!"H2".equalsIgnoreCase(productName)) {
                new ExternalDatabaseValidator(context).validate(connection, productName);
                return;
            }
            new H2BaselineInitializer(context).initialize(connection);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Database baseline initialization failed", e);
        }
    }

    List<String> schemaResources() {
        return context.catalog().schemaResources(contributors);
    }

    List<String> seedResources() {
        return context.catalog().seedResources(contributors);
    }

    Set<String> expectedTables() {
        return context.catalog().expectedTables(contributors);
    }

    private DataSource resolveDataSource() {
        DataSource dataSource = dataSources.get("agent");
        if (dataSource == null) {
            dataSource = dataSources.get("agentDataSource");
        }
        if (dataSource == null && !dataSources.isEmpty()) {
            dataSource = dataSources.values().iterator().next();
        }
        if (dataSource == null) {
            throw new IllegalStateException(
                    "No DataSource is available for database initialization");
        }
        return dataSource;
    }

    private void validateProvider(String productName) {
        String provider = databaseProperties.normalizedProvider();
        boolean matches =
                switch (provider) {
                    case "h2" -> "H2".equalsIgnoreCase(productName);
                    case "mysql" -> productName.toLowerCase(Locale.ROOT).contains("mysql");
                    case "postgresql" ->
                            productName.toLowerCase(Locale.ROOT).contains("postgresql");
                    default -> false;
                };
        if (!matches) {
            throw new IllegalStateException(
                    "Database provider mismatch: configured="
                            + provider
                            + ", actual="
                            + productName);
        }
    }
}
