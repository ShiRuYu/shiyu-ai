package com.shiyu.ai.education.implementation.database;

import com.shiyu.ai.common.foundation.database.DatabaseBaselineContributor;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 教育域的数据初始化贡献者（执行顺序 100）：声明建表脚本与七份种子脚本
 * （权限、导航、教育主数据、学习进度、课程、资源及资源变体），每次启动幂等执行。
 */
@Component
public final class EducationDatabaseBaselineContributor
        implements DatabaseBaselineContributor {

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
}
