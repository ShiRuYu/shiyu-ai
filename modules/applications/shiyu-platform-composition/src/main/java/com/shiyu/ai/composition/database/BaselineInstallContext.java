package com.shiyu.ai.composition.database;

import com.shiyu.ai.common.foundation.database.DatabaseBaselineContributor;
import com.shiyu.ai.common.mybatis.config.DatabaseInfrastructureProperties;

import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * 各方言初始化流程共享的协作对象。
 *
 * <p>{@code schemaResources}/{@code seedResources}/{@code expectedTables} 以 Supplier 传入，
 * 是因为 {@link DatabaseInitializer} 的这三个包级可见方法是留给测试重写（匿名子类）的扩展点，
 * 流程里必须走 Supplier 才能命中子类重写后的方法，而不是直接读目录。
 */
record BaselineInstallContext(
        PathMatchingResourcePatternResolver resourceResolver,
        List<DatabaseBaselineContributor> contributors,
        DatabaseInfrastructureProperties databaseProperties,
        BaselineResourceCatalog catalog,
        BaselineMarkerStore markerStore,
        BaselineSchemaValidator validator,
        DatabaseMigrationRunner migrationRunner,
        Supplier<List<String>> schemaResources,
        Supplier<List<String>> seedResources,
        Supplier<Set<String>> expectedTables) {

    /** 是否有 contributor 声明了 education 表，即 education 基线已启用。 */
    boolean hasEducationBaselineContributor() {
        return contributors.stream()
                .map(DatabaseBaselineContributor::expectedTables)
                .filter(java.util.Objects::nonNull)
                .anyMatch(
                        tables -> tables.stream().anyMatch(table -> table.startsWith("EDU_")));
    }

    /** education 基线启用、但库里一张 EDU_ 表都没有：该库当初装基线时就没装 education，只能手动重建。 */
    void ensureEducationBaselinePresent(Set<String> existingTables) {
        if (hasEducationBaselineContributor()
                && existingTables.stream().noneMatch(table -> table.startsWith("EDU_"))) {
            throw new IllegalStateException(
                    "Education baseline is enabled but this database was installed without"
                            + " Education; manual rebuild required");
        }
    }

    /** 校验“库里已有的表与列”是否与当前基线一致。 */
    void assertSchema(java.sql.Connection connection) throws Exception {
        validator.assertExpectedTables(
                validator.loadPublicTables(connection), expectedTables.get());
        validator.assertExpectedColumns(connection);
    }
}
