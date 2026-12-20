package com.shiyu.ai.composition.database;

import com.shiyu.ai.common.foundation.database.DatabaseBaselineContributor;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * 基线资源目录：全新安装用的 schema/seed 脚本清单，以及基线应有的表清单。
 *
 * <p>平台自带的清单写死在这里，各模块通过 {@link DatabaseBaselineContributor} 追加自己的
 * schema/seed 资源与期望表；合并时按 contributor 的 {@code order()} 排序。
 */
final class BaselineResourceCatalog {

    private static final List<String> DEFAULT_SCHEMA_RESOURCES =
            List.of(
                    "classpath:db/baseline/h2/schema/application/00_baseline.sql",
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

    private static final Set<String> PLATFORM_EXPECTED_TABLES =
            Set.of(
                    "COMMON_SCHEMA_BASELINE",
                    "MODEL_AI_MODEL",
                    "MODEL_AI_PLATFORM",
                    "AGENT_CHECKPOINT",
                    "AGENT_DEF",
                    "AGENT_EXECUTION",
                    "AGENT_INTENT_DEF",
                    "AGENT_NODE_EXECUTION",
                    "AGENT_VERSION",
                    "GOVERNANCE_USAGE_RECORD",
                    "AUTH_AUTH_CODE",
                    "AUTH_MENU",
                    "AUTH_ROLE",
                    "AUTH_ROLE_SCOPE_AUTH_CODE",
                    "AUTH_ROLE_SCOPE_MENU",
                    "AUTH_TENANT",
                    "AUTH_TENANT_AUTH_CODE",
                    "AUTH_TENANT_MENU",
                    "AUTH_USER",
                    "AUTH_USER_SCOPE_ROLE",
                    "COMMON_DICT",
                    "KNOWLEDGE_AUDIT_LOG",
                    "KNOWLEDGE_BASE",
                    "KNOWLEDGE_DIFFICULTY_SCALE",
                    "KNOWLEDGE_DIFFICULTY_SCALE_LEVEL",
                    "KNOWLEDGE_DOCUMENT",
                    "KNOWLEDGE_DOCUMENT_RELATION",
                    "KNOWLEDGE_DOCUMENT_VERSION",
                    "KNOWLEDGE_DOC_RELATION",
                    "KNOWLEDGE_EVALUATION_CASE",
                    "KNOWLEDGE_INGESTION_JOB",
                    "KNOWLEDGE_RELATION",
                    "KNOWLEDGE_REVIEW_RECORD",
                    "KNOWLEDGE_SPACE",
                    "KNOWLEDGE_SPACE_MEMBER",
                    "CHAT_CONVERSATION",
                    "CHAT_MESSAGE",
                    "CHAT_GENERATION_RUN",
                    "CHAT_GENERATION_ACTIVE",
                    "CHAT_IDEMPOTENCY_KEY",
                    "CHAT_CHARACTER_ASSET",
                    "CHAT_PERSONA_ASSET",
                    "CHAT_LOREBOOK_ASSET",
                    "CHAT_PROMPT_TEMPLATE",
                    "CHAT_GROUP_CHAT",
                    "PLUGIN_MARKET_ENTRY",
                    "AI_APP",
                    "AI_APP_VERSION",
                    "AI_RUN",
                    "AI_RUN_EVENT",
                    "AI_TOOL_APPROVAL",
                    "AGENT_PROMPT_TEMPLATE",
                    "GOVERNANCE_QUOTA_TENANT",
                    "GOVERNANCE_QUOTA_RESERVATION",
                    "CHAT_GENERATION_POSTPROCESSING",
                    "AGENT_EVAL_DATASET",
                    "AGENT_EVAL_CASE",
                    "AGENT_EVAL_RUN",
                    "MEMORY_EVENT",
                    "MEMORY_ENTITY",
                    "MEMORY_EDGE",
                    "MEMORY_CONSOLIDATION_JOB",
                    "MEMORY_RETRIEVAL_TRACE",
                    "OBSERVATION_AUDIT_LOG",
                    "OBSERVATION_EXECUTION_TIMELINE",
                    "STORAGE_OBJECT",
                    "STORAGE_UPLOAD_CHUNK",
                    "STORAGE_UPLOAD_SESSION",
                    "VECTOR_KNOWLEDGE_CHUNK");

    /** 由基础设施（事件 outbox/inbox、向量存储）自行创建、不属于基线安装范围的表，校验时允许存在。 */
    static final Set<String> INFRASTRUCTURE_TABLES =
            Set.of("SHIYU_VECTOR_ITEM", "SHIYU_EVENT_OUTBOX", "SHIYU_EVENT_INBOX", "AUTH_CAPTCHA");

    /** 由幂等增补脚本创建、但不属于破坏式 baseline 的表，校验时允许存在。 */
    static final Set<String> UPDATE_TABLES =
            Set.of(
                    "AUTH_TENANT_MODULE",
                    "MODEL_ROUTE_POLICY",
                    "GOVERNANCE_QUOTA_TENANT",
                    "GOVERNANCE_QUOTA_RESERVATION",
                    "CHAT_GENERATION_POSTPROCESSING",
                    "CHAT_IDEMPOTENCY_KEY");

    List<String> schemaResources(List<DatabaseBaselineContributor> contributors) {
        return mergeResources(
                DEFAULT_SCHEMA_RESOURCES, contributors, DatabaseBaselineContributor::schemaResources);
    }

    List<String> seedResources(List<DatabaseBaselineContributor> contributors) {
        return mergeResources(
                DEFAULT_SEED_RESOURCES, contributors, DatabaseBaselineContributor::seedResources);
    }

    Set<String> expectedTables(List<DatabaseBaselineContributor> contributors) {
        Set<String> expected = new java.util.LinkedHashSet<>(PLATFORM_EXPECTED_TABLES);
        contributors.stream()
                .sorted(Comparator.comparingInt(DatabaseBaselineContributor::order))
                .map(DatabaseBaselineContributor::expectedTables)
                .filter(java.util.Objects::nonNull)
                .forEach(expected::addAll);
        return Set.copyOf(expected);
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
