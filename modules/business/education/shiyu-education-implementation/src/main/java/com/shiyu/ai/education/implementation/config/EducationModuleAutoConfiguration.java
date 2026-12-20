package com.shiyu.ai.education.implementation.config;

import com.shiyu.ai.common.foundation.module.ConditionalOnBusinessModule;
import com.shiyu.ai.common.foundation.module.BusinessModuleDescriptor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 教育业务模块的自动配置：模块开关为 education（缺省开启）时扫描
 * {@code com.shiyu.ai.education.implementation} 包注册全部组件，并启用定时任务。
 */
@AutoConfiguration
@ConditionalOnBusinessModule(value = "education", matchIfMissing = true)
@ComponentScan(basePackages = "com.shiyu.ai.education.implementation")
@EnableScheduling
public class EducationModuleAutoConfiguration {

    /**
     * 发布教育模块的路由和权限边界，供通用 Web 授权拦截器消费。
     *
     * @return 教育模块描述。
     */
    @Bean
    public BusinessModuleDescriptor educationModuleDescriptor() {
        return BusinessModuleDescriptor.of(
                "education", "教育", "/api/education", "education:");
    }
}
