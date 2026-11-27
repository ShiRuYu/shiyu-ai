package com.shiyu.ai.composition.database;

import java.util.ArrayList;
import java.util.List;

/**
 * 基线版本迁移注册表：按目标版本号升序登记每一次升级。
 *
 * <p>此前基线版本不匹配时只有一条路——抛“手动重建”。现在启动时发现库版本落后，会按顺序依次执行
 * 从当前版本到基线版本的全部迁移，每完成一步就把 marker 里的版本号推进一步；升到基线版本后
 * 再走正常的校验与增补流程。
 *
 * <p>已登记的版本跨度：3 → 4。仓库的可见 git 历史是单提交，没有 3 → 4 的 schema diff 记录，
 * 这一步的内容就是 2026-09-14 至 2026-11-27 之间累积的 16 个增补脚本（与每次启动都会执行的
 * 幂等增补是同一批脚本），即此前一个 v3 库在每次启动时本应得到、却被版本检查挡住的全部变更。
 * 下一次基线升级时，在下面追加一个 {@code targetVersion} 更大的条目即可；脚本本身要保持幂等，
 * 因为迁移失败重试时会重新执行。
 */
final class BaselineMigrationRegistry {

    /** 全部已登记的迁移，按目标版本号升序。 */
    static final List<BaselineMigration> MIGRATIONS =
            List.of(
                    new BaselineMigration(
                            4,
                            "Apply accumulated update scripts (2026-09-14..2026-11-27)",
                            BaselineUpdateRegistry.UPDATES));

    private BaselineMigrationRegistry() {}

    /**
     * 返回把数据库从 {@code currentVersion} 升到 {@code baselineVersion} 需要依次执行的迁移。
     *
     * @throws IllegalStateException 当前版本高于基线版本（不支持降级），或版本区间内有未登记的迁移
     *     （缺口版本只能手动处理）
     */
    static List<BaselineMigration> pendingMigrations(int currentVersion, int baselineVersion) {
        if (currentVersion > baselineVersion) {
            throw new IllegalStateException(
                    "Unsupported database baseline: version "
                            + currentVersion
                            + " is newer than the supported baseline "
                            + baselineVersion
                            + "; manual rebuild required");
        }
        List<BaselineMigration> pending = new ArrayList<>();
        for (int version = currentVersion + 1; version <= baselineVersion; version++) {
            int target = version;
            BaselineMigration migration =
                    MIGRATIONS.stream()
                            .filter(candidate -> candidate.targetVersion() == target)
                            .findFirst()
                            .orElseThrow(
                                    () ->
                                            new IllegalStateException(
                                                    "Unsupported database baseline: no migration"
                                                            + " registered for version "
                                                            + target
                                                            + "; manual rebuild required"));
            pending.add(migration);
        }
        return List.copyOf(pending);
    }
}
