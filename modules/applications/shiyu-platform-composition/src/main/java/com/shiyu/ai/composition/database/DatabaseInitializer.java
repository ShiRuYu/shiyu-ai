package com.shiyu.ai.composition.database;

import com.shiyu.ai.common.foundation.database.DatabaseBaselineContributor;
import com.shiyu.ai.common.mybatis.config.DatabaseInfrastructureProperties;

import jakarta.annotation.PostConstruct;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.sql.DataSource;

/**
 * 数据初始化门面：启动时按数据库产品名把初始化工作分派给各方言的流程类。
 *
 * <p>不做数据版本检测，也没有版本标记表：H2 与 PostgreSQL 每次启动都幂等执行建表、种子与
 * 增补脚本，空库完整建好、已有库复用数据且只补缺失项。脚本与旧数据不兼容时启动失败，
 * 由用户手动删除旧数据后重启，不做自动迁移或修复。其他外部数据库（如 MySQL）没有内置脚本，
 * 直接复用已有数据，不安装也不校验。
 *
 * <p>{@code schemaResources()}/{@code seedResources()} 保持包级可见且可重写：
 * 测试用匿名子类重写它们来模拟初始化失败。
 */
@Slf4j
@Component
public class DatabaseInitializer {

    private final Map<String, DataSource> dataSources;
    private final DatabaseInfrastructureProperties databaseProperties;
    private final List<DatabaseBaselineContributor> contributors;
    private final BaselineResourceCatalog catalog = new BaselineResourceCatalog();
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
        this.context =
                new BaselineInstallContext(
                        new PathMatchingResourcePatternResolver(applicationContext),
                        hasEducationContributor(this.contributors),
                        this::schemaResources,
                        this::seedResources);
    }

    /** 启动时初始化数据；按数据库产品名分派给对应的方言流程。 */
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
                log.warn(
                        "External database {} has no built-in initialization scripts;"
                                + " reusing existing data as-is",
                        productName);
                return;
            }
            new H2BaselineInitializer(context).initialize(connection);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(
                    "Database initialization failed; existing data may be incompatible,"
                            + " delete the old database manually and restart",
                    e);
        }
    }

    List<String> schemaResources() {
        return catalog.schemaResources(contributors);
    }

    List<String> seedResources() {
        return catalog.seedResources(contributors);
    }

    /** 是否有 contributor 贡献了 education 资源，即 education 初始化已启用。 */
    private static boolean hasEducationContributor(
            List<DatabaseBaselineContributor> contributors) {
        return contributors.stream()
                .flatMap(
                        contributor ->
                                java.util.stream.Stream.concat(
                                        nullSafe(contributor.schemaResources()).stream(),
                                        nullSafe(contributor.seedResources()).stream()))
                .anyMatch(resource -> resource.contains("/education/"));
    }

    private static List<String> nullSafe(java.util.Collection<String> resources) {
        return resources == null ? List.of() : List.copyOf(resources);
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
