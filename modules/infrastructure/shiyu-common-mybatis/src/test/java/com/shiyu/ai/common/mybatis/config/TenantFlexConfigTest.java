package com.shiyu.ai.common.mybatis.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.mybatisflex.core.tenant.TenantFactory;
import com.mybatisflex.core.tenant.TenantManager;
import com.shiyu.ai.common.mybatis.tenant.ContextTenantFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;

/**
 * 验证租户过滤自动装配：单独引入本模块即登记默认租户工厂并装入 TenantManager
 * （不靠组合根 {@code @Import}，避免 fail-open）；容器已有 TenantFactory 时
 * 默认工厂退让，已导入 TenantFlexConfig / ContextTenantFactory 时不双注册。
 */
class TenantFlexConfigTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(TenantFlexConfig.class));

    /** 测试前 TenantManager 中的工厂，测后还原，避免静态状态污染其它测试。 */
    private TenantFactory previousFactory;

    @BeforeEach
    void capturePreviousFactory() {
        previousFactory = TenantManager.getTenantFactory();
    }

    @AfterEach
    void restorePreviousFactory() {
        TenantManager.setTenantFactory(previousFactory);
    }

    @Test
    void tenantFlexConfigIsListedAsBootAutoConfiguration() throws Exception {
        String resourceName =
                "META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports";
        Enumeration<URL> resources =
                TenantFlexConfig.class.getClassLoader().getResources(resourceName);
        boolean found = false;
        while (resources.hasMoreElements()) {
            try (var stream = resources.nextElement().openStream()) {
                if (new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                        .contains(TenantFlexConfig.class.getName())) {
                    found = true;
                    break;
                }
            }
        }
        assertThat(found).isTrue();
    }

    @Test
    void standaloneModuleRegistersContextTenantFactory() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasSingleBean(TenantFlexConfig.class);
                    assertThat(context).hasSingleBean(TenantFactory.class);
                    assertThat(context).hasSingleBean(ContextTenantFactory.class);
                    assertThat(TenantManager.getTenantFactory())
                            .isSameAs(context.getBean(ContextTenantFactory.class));
                });
    }

    @Test
    void existingTenantFactoryBacksOffDefault() {
        contextRunner
                .withUserConfiguration(CustomTenantFactoryConfiguration.class)
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(TenantFactory.class);
                            assertThat(context).doesNotHaveBean(ContextTenantFactory.class);
                            assertThat(TenantManager.getTenantFactory())
                                    .isSameAs(context.getBean(TenantFactory.class));
                        });
    }

    @Test
    void importedContextTenantFactoryIsNotRegisteredTwice() {
        contextRunner
                .withUserConfiguration(ImportedContextTenantFactoryConfiguration.class)
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(TenantFactory.class);
                            assertThat(context).hasSingleBean(ContextTenantFactory.class);
                            assertThat(TenantManager.getTenantFactory())
                                    .isSameAs(context.getBean(ContextTenantFactory.class));
                        });
    }

    @Test
    void importedTenantFlexConfigIsNotRegisteredTwice() {
        contextRunner
                .withUserConfiguration(TenantFlexConfig.class)
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(TenantFlexConfig.class);
                            assertThat(context).hasSingleBean(TenantFactory.class);
                            assertThat(context).hasSingleBean(ContextTenantFactory.class);
                        });
    }

    /** 应用自备租户工厂的装配，验证默认工厂退让。 */
    @Configuration(proxyBeanMethods = false)
    static class CustomTenantFactoryConfiguration {

        /**
         * 返回固定租户的自定义工厂。
         *
         * @return 自定义租户工厂
         */
        @Bean
        TenantFactory customTenantFactory() {
            return new TenantFactory() {
                @Override
                public Object[] getTenantIds() {
                    return new Object[] {1L};
                }

                @Override
                public Object[] getTenantIds(String tableName) {
                    return getTenantIds();
                }
            };
        }
    }

    /** 应用已 {@code @Import} 上下文租户工厂的装配，验证不双注册。 */
    @Configuration(proxyBeanMethods = false)
    @Import(ContextTenantFactory.class)
    static class ImportedContextTenantFactoryConfiguration {}
}
