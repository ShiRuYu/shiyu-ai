package com.shiyu.ai.composition.database;

import com.shiyu.ai.composition.database.BaselineMarkerStore.BaselineMarker;

import lombok.extern.slf4j.Slf4j;

import java.sql.Connection;
import java.util.Set;

/**
 * 非 H2、非 PostgreSQL 的外部数据库：不做安装与迁移，只校验——库必须已预先按基线建好，
 * 且版本与种子档案与当前基线一致。
 */
@Slf4j
final class ExternalDatabaseValidator {

    private final BaselineInstallContext context;

    ExternalDatabaseValidator(BaselineInstallContext context) {
        this.context = context;
    }

    void validate(Connection connection, String productName) throws Exception {
        Set<String> existingTables = context.validator().loadPublicTables(connection);
        if (!existingTables.contains(DatabaseInitializer.BASELINE_TABLE)) {
            throw new IllegalStateException(
                    "External database "
                            + productName
                            + " requires a pre-provisioned schema baseline marked by "
                            + DatabaseInitializer.BASELINE_TABLE);
        }
        BaselineMarker marker = context.markerStore().readMarker(connection);
        if (!DatabaseInitializer.BASELINE_VERSION.equals(marker.version())
                || !DatabaseInitializer.SEED_PROFILE.equals(marker.seedProfile())) {
            throw BaselineMarkerStore.unsupportedBaseline(
                    marker,
                    DatabaseInitializer.BASELINE_VERSION,
                    DatabaseInitializer.SEED_PROFILE);
        }
        context.validator()
                .assertExpectedTables(existingTables, context.expectedTables().get());
        context.validator().assertExpectedColumns(connection);
        log.info(
                "External database baseline {} ({}) validated: {} application tables",
                DatabaseInitializer.BASELINE_VERSION,
                DatabaseInitializer.SEED_PROFILE,
                context.expectedTables().get().size() - 1);
    }
}
