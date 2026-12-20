package com.shiyu.ai.education.implementation.database;

import com.shiyu.ai.common.foundation.database.DatabaseBaselineContributor;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * 教育域的数据库基线贡献者（执行顺序 100）：声明 H2 基线的建表脚本、
 * 七份种子脚本（权限、导航、教育主数据、学习进度、课程、资源及资源变体），
 * 以及建库后应存在的 26 张 {@code EDU_*} 表清单，供基线校验核对。
 */
@Component
public final class EducationDatabaseBaselineContributor
        implements DatabaseBaselineContributor {

    private static final Set<String> TABLES =
            Set.of(
                    "EDU_ABILITY",
                    "EDU_ACHIEVEMENT",
                    "EDU_CHAPTER",
                    "EDU_COURSE",
                    "EDU_COURSE_CHAPTER",
                    "EDU_COURSE_KNOWLEDGE",
                    "EDU_COURSE_SECTION",
                    "EDU_EXAM",
                    "EDU_EXAM_ATTEMPT",
                    "EDU_EXAM_ATTEMPT_QUESTION",
                    "EDU_EXAM_QUESTION",
                    "EDU_EXAM_SECTION",
                    "EDU_KNOWLEDGE_TEXTBOOK",
                    "EDU_QUESTION",
                    "EDU_QUESTION_KNOWLEDGE",
                    "EDU_RESOURCE",
                    "EDU_RESOURCE_KNOWLEDGE",
                    "EDU_REVIEW_TASK",
                    "EDU_STUDENT",
                    "EDU_STUDY_PLAN",
                    "EDU_STUDY_PLAN_ITEM",
                    "EDU_STUDY_RECORD",
                    "EDU_SUBJECT",
                    "EDU_TEACHER",
                    "EDU_TEXTBOOK",
                    "EDU_WRONG_QUESTION");

    @Override
    public int order() {
        return 100;
    }

    @Override
    public List<String> schemaResources() {
        return List.of("classpath:db/baseline/h2/schema/education/07_education.sql");
    }

    @Override
    public List<String> seedResources() {
        return List.of(
                "classpath:db/baseline/h2/seed/education/01_auth.sql",
                "classpath:db/baseline/h2/seed/education/02_navigation.sql",
                "classpath:db/baseline/h2/seed/education/07_education.sql",
                "classpath:db/baseline/h2/seed/education/08_learning_progress.sql",
                "classpath:db/baseline/h2/seed/education/09_curriculum.sql",
                "classpath:db/baseline/h2/seed/education/10_resources.sql",
                "classpath:db/baseline/h2/seed/education/11_resource_variants.sql");
    }

    @Override
    public Set<String> expectedTables() {
        return TABLES;
    }
}
