package com.shiyu.ai.composition.config;

import com.shiyu.ai.common.mybatis.config.AgentDataSourceConfiguration;
import com.shiyu.ai.common.mybatis.tenant.ContextTenantFactory;
import com.shiyu.ai.common.mybatis.config.DatabaseInfrastructureConfiguration;
import com.shiyu.ai.common.mybatis.config.TenantFlexConfig;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;

/**
 * 平台组合根：导入数据源与租户基础设施配置，并扫描 composition 及 IAM、Agent、Conversation、
 * Model、Memory、Knowledge、Tooling、Governance 实现包与 common-web、common-storage、web 包，
 * 把各模块装配成单体应用；事件实现由引入的模块决定（默认 event-spring，
 * 引入 event-kafka 时 Kafka 优先）。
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

}
