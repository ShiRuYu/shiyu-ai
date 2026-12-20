package com.shiyu.ai.composition.config;

import com.shiyu.ai.common.mybatis.config.AgentDataSourceConfiguration;
import com.shiyu.ai.common.mybatis.tenant.ContextTenantFactory;
import com.shiyu.ai.common.mybatis.config.DatabaseInfrastructureConfiguration;
import com.shiyu.ai.common.mybatis.config.TenantFlexConfig;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

/**
 * 平台组合根：导入数据源与租户基础设施配置，并扫描 composition 及 IAM、Agent、Conversation、
 * Model、Memory、Knowledge、Tooling、Governance 实现包与 common-web、common-storage、web 包，
 * 把各模块装配成单体应用；若配置了事件 provider 但 classpath 无 shiyu-common-event，启动时报错。
 */
@AutoConfiguration
@Import({
    AgentDataSourceConfiguration.class,
    ContextTenantFactory.class,
    DatabaseInfrastructureConfiguration.class,
    TenantFlexConfig.class
})
@ComponentScan(
        basePackages = {
            "com.shiyu.ai.composition",
            "com.shiyu.ai.iam.implementation",
            "com.shiyu.ai.agent.implementation",
            "com.shiyu.ai.conversation.implementation",
            "com.shiyu.ai.model.implementation",
            "com.shiyu.ai.memory.implementation",
            "com.shiyu.ai.knowledge.implementation",
            "com.shiyu.ai.tooling.implementation",
            "com.shiyu.ai.governance.implementation",
            "com.shiyu.ai.common.web",
            "com.shiyu.ai.common.storage",
            "com.shiyu.ai.web"
        })
public class PlatformCompositionAutoConfiguration {

    @Bean
    @ConditionalOnMissingClass(
            "com.shiyu.ai.common.event.config.EventInfrastructureConfiguration")
    InitializingBean eventInfrastructureAvailabilityCheck(Environment environment) {
        return () -> {
            String provider = environment.getProperty("shiyu.infrastructure.event.provider");
            if (StringUtils.hasText(provider)) {
                throw new IllegalStateException(
                        "Event provider '" + provider.trim()
                                + "' is configured, but shiyu-common-event is not on the classpath. "
                                + "Add the optional shiyu-common-event dependency or remove "
                                + "shiyu.infrastructure.event.provider.");
            }
        };
    }
}
