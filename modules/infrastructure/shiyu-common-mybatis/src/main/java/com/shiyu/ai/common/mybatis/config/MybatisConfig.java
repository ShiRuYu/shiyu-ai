package com.shiyu.ai.common.mybatis.config;

import com.mybatisflex.spring.boot.MyBatisFlexCustomizer;
import com.shiyu.ai.common.foundation.factory.YmlPropertySourceFactory;
import com.shiyu.ai.common.mybatis.handler.AuditFieldListener;
import com.shiyu.ai.common.mybatis.handler.TenantConsistencyListener;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.PropertySource;

import java.util.function.Supplier;

/**
 * MyBatis-Flex 基础装配：加载 {@code application-common-mybatis.yml}，
 * 并为全部实体注册审计字段与租户一致性监听器。
 */
@Configuration
@PropertySource(
        value = "classpath:application-common-mybatis.yml",
        factory = YmlPropertySourceFactory.class)
public class MybatisConfig {

    /**
     * 返回 Flex 定制器：对 {@code Object.class} 注册 insert/update 两类监听——
     * AuditFieldListener 补审计字段、TenantConsistencyListener 校验租户作用域，
     * 使全部实体统一生效，无须逐个 DO 声明。
     *
     * @param auditOperatorSupplier 装配层提供的审计操作人供应器（Web 层以当前
     *                              用户上下文实现），缺失时审计操作人恒为 "unknown"
     * @return MyBatis-Flex 定制器
     */
    /**
     * 无操作人供应器版本：审计操作人恒为 "unknown"，供无 Web 层装配的
     * 测试与批处理直接调用。
     *
     * @return MyBatis-Flex 定制器
     */
    public MyBatisFlexCustomizer mybatisFlexCustomizer() {
        return config -> {
            AuditFieldListener auditListener = new AuditFieldListener();
            TenantConsistencyListener tenantListener = new TenantConsistencyListener();
            config.registerInsertListener(auditListener, Object.class);
            config.registerUpdateListener(auditListener, Object.class);
            config.registerInsertListener(tenantListener, Object.class);
            config.registerUpdateListener(tenantListener, Object.class);
        };
    }

    @Bean
    public MyBatisFlexCustomizer mybatisFlexCustomizer(
            @Qualifier("auditOperatorSupplier")
                    ObjectProvider<Supplier<String>> auditOperatorSupplier) {
        return config -> {
            AuditFieldListener auditListener =
                    new AuditFieldListener(auditOperatorSupplier.getIfAvailable());
            TenantConsistencyListener tenantListener = new TenantConsistencyListener();
            config.registerInsertListener(auditListener, Object.class);
            config.registerUpdateListener(auditListener, Object.class);
            config.registerInsertListener(tenantListener, Object.class);
            config.registerUpdateListener(tenantListener, Object.class);
        };
    }

}
