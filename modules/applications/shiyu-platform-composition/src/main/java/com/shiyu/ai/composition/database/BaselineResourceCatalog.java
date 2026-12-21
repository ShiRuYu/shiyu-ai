package com.shiyu.ai.composition.database;

import com.shiyu.ai.common.foundation.database.DatabaseBaselineContributor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/**
 * 初始化资源目录：每次启动执行的建表与种子脚本清单。
 *
 * <p>平台自带的清单写死在这里，各模块通过 {@link DatabaseBaselineContributor} 追加自己的
 * 建表/种子资源；合并时按 contributor 的 {@code order()} 排序。建表脚本带 {@code IF NOT EXISTS}、
 * 种子 INSERT 由 {@link IdempotentScriptExecutor} 跳过已存在的行，因此同一份清单可对空库与
 * 已有库重复执行，不做数据版本检测。
 */
final class BaselineResourceCatalog {

    private static final List<String> DEFAULT_SCHEMA_RESOURCES =
            List.of(
                    "classpath:db/baseline/h2/schema/storage/01_storage.sql",
                    "classpath:db/baseline/h2/schema/common/02_common.sql",
                    "classpath:db/baseline/h2/schema/iam/03_auth.sql",
                    "classpath:db/baseline/h2/schema/agent/04_agent.sql",
                    "classpath:db/baseline/h2/schema/model/04_model.sql",
                    "classpath:db/baseline/h2/schema/governance/05_governance.sql",
                    "classpath:db/baseline/h2/schema/knowledge/06_knowledge.sql",
                    "classpath:db/baseline/h2/schema/knowledge/09_vector.sql",
                    "classpath:db/baseline/h2/schema/governance/10_observation.sql",
                    "classpath:db/baseline/h2/schema/conversation/11_conversation.sql",
                    "classpath:db/baseline/h2/schema/memory/12_memory_magma.sql",
                    "classpath:db/baseline/h2/schema/tooling/15_plugin_market.sql",
                    "classpath:db/baseline/h2/schema/agent/16_ai_runtime.sql");

    private static final List<String> DEFAULT_SEED_RESOURCES =
            List.of(
                    "classpath:db/baseline/h2/seed/common/01_common.sql",
                    "classpath:db/baseline/h2/seed/iam/02_auth.sql",
                    "classpath:db/baseline/h2/seed/agent/03_agent.sql",
                    "classpath:db/baseline/h2/seed/agent/04_app_runtime.sql",
                    "classpath:db/baseline/h2/seed/model/03_model.sql",
                    "classpath:db/baseline/h2/seed/knowledge/04_knowledge.sql",
                    "classpath:db/baseline/h2/seed/knowledge/06_demo_content.sql",
                    "classpath:db/baseline/h2/seed/iam/05_navigation.sql",
                    "classpath:db/baseline/h2/seed/conversation/11_conversation.sql",
                    "classpath:db/baseline/h2/seed/governance/10_governance.sql",
                    "classpath:db/baseline/h2/seed/memory/12_memory.sql",
                    "classpath:db/baseline/h2/seed/tooling/15_plugin_market.sql");

    List<String> schemaResources(List<DatabaseBaselineContributor> contributors) {
        return mergeResources(
                DEFAULT_SCHEMA_RESOURCES, contributors, DatabaseBaselineContributor::schemaResources);
    }

    List<String> seedResources(List<DatabaseBaselineContributor> contributors) {
        return mergeResources(
                DEFAULT_SEED_RESOURCES, contributors, DatabaseBaselineContributor::seedResources);
    }

    private List<String> mergeResources(
            List<String> platformResources,
            List<DatabaseBaselineContributor> contributors,
            Function<DatabaseBaselineContributor, Collection<String>> extractor) {
        List<String> resources = new ArrayList<>(platformResources);
        contributors.stream()
                .sorted(Comparator.comparingInt(DatabaseBaselineContributor::order))
                .map(extractor)
                .filter(java.util.Objects::nonNull)
                .forEach(resources::addAll);
        return List.copyOf(resources);
    }
}
