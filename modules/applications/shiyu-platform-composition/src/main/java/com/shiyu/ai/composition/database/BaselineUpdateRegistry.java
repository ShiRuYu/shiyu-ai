package com.shiyu.ai.composition.database;

import java.util.List;

/**
 * 数据库增补脚本的唯一来源。
 *
 * <p>此前 H2 的增补清单以硬编码列表写在 {@code DatabaseInitializer} 里，PostgreSQL 的清单则写在
 * {@code db/baseline/postgresql/update-manifest.txt} 里（文件头自称“生成文件”，但仓库里并没有生成器，
 * 两份清单只能靠人工同步）。现在两份清单合并为这一处：H2 初始化、PostgreSQL 初始化与基线迁移链
 * 都遍历同一份注册表，顺序与内容以这里为准。
 *
 * <p>新增增补脚本时只改这里：同时补 H2 与 PostgreSQL 两个方言的脚本文件，并在下面加一行；不要再去别处
 * 另起一份清单。
 */
final class BaselineUpdateRegistry {

    /** 全部增补脚本，按执行顺序排列；与此前两份清单的顺序一致。 */
    static final List<BaselineUpdate> UPDATES =
            List.of(
                    new BaselineUpdate(
                            "classpath:db/updates/iam/20260914_platform_usage.sql",
                            "classpath:db/updates/postgresql/iam/20260914_platform_usage.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/iam/20260916_tenant_module_access.sql",
                            "classpath:db/updates/postgresql/iam/20260916_tenant_module_access.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/iam/20260923_permission_alignment.sql",
                            "classpath:db/updates/postgresql/iam/20260923_permission_alignment.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/education/20261005_exam_attempt.sql",
                            "classpath:db/updates/postgresql/education/20261005_exam_attempt.sql",
                            true),
                    new BaselineUpdate(
                            "classpath:db/updates/education/20261006_question_purpose.sql",
                            "classpath:db/updates/postgresql/education/20261006_question_purpose.sql",
                            true),
                    new BaselineUpdate(
                            "classpath:db/updates/knowledge/20261007_demo_education_access.sql",
                            "classpath:db/updates/postgresql/knowledge/20261007_demo_education_access.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/education/20261007_practice_submission.sql",
                            "classpath:db/updates/postgresql/education/20261007_practice_submission.sql",
                            true),
                    new BaselineUpdate(
                            "classpath:db/updates/model/20261011_deepseek_flash.sql",
                            "classpath:db/updates/postgresql/model/20261011_deepseek_flash.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/agent/20261012_checkpoint_pointer.sql",
                            "classpath:db/updates/postgresql/agent/20261012_checkpoint_pointer.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/agent/20261013_sample_apps.sql",
                            "classpath:db/updates/postgresql/agent/20261013_sample_apps.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/agent/20261014_seed_deepseek_graphs.sql",
                            "classpath:db/updates/postgresql/agent/20261014_seed_deepseek_graphs.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/governance/20261024_quota_state.sql",
                            "classpath:db/updates/postgresql/governance/20261024_quota_state.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/conversation/20261024_idempotency_fingerprint.sql",
                            "classpath:db/updates/postgresql/conversation/20261024_idempotency_fingerprint.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/conversation/20261024_generation_postprocessing.sql",
                            "classpath:db/updates/postgresql/conversation/20261024_generation_postprocessing.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/agent/20261027_version_numeric_delete_flag.sql",
                            "classpath:db/updates/postgresql/agent/20261027_version_numeric_delete_flag.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/iam/20261127_email_verified.sql",
                            "classpath:db/updates/postgresql/iam/20261127_email_verified.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/agent/20261220_agent_prompt_template.sql",
                            "classpath:db/updates/postgresql/agent/20261220_agent_prompt_template.sql",
                            false),
                    new BaselineUpdate(
                            "classpath:db/updates/education/20261220_review_task_unique.sql",
                            "classpath:db/updates/postgresql/education/20261220_review_task_unique.sql",
                            true),
                    new BaselineUpdate(
                            "classpath:db/updates/education/20261220_wrong_question_correct_times.sql",
                            "classpath:db/updates/postgresql/education/20261220_wrong_question_correct_times.sql",
                            true),
                    new BaselineUpdate(
                            "classpath:db/updates/iam/20261221_orphan_user_default_role.sql",
                            "classpath:db/updates/postgresql/iam/20261221_orphan_user_default_role.sql",
                            false));

    private BaselineUpdateRegistry() {}

    /** 返回本次应执行的增补脚本；未启用 education 基线时跳过 education 专属脚本。 */
    static List<BaselineUpdate> updates(boolean educationEnabled) {
        if (educationEnabled) {
            return UPDATES;
        }
        return UPDATES.stream().filter(update -> !update.educationOnly()).toList();
    }
}
