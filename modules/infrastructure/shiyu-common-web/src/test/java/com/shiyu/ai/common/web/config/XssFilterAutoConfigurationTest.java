package com.shiyu.ai.common.web.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.shiyu.ai.common.web.filter.XssFilter;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 验证 XSS 过滤默认开启、显式关闭生效、以及与 shiyu-ai-web FilterConfig 的去重。
 */
class XssFilterAutoConfigurationTest {

    private final WebApplicationContextRunner contextRunner =
            new WebApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(XssFilterAutoConfiguration.class));

    @Test
    void registersXssFilterByDefault() {
        contextRunner.run(
                context -> {
                    assertThat(context).hasSingleBean(FilterRegistrationBean.class);
                    FilterRegistrationBean<?> registration =
                            context.getBean(FilterRegistrationBean.class);
                    assertThat(registration.getFilter()).isInstanceOf(XssFilter.class);
                    assertThat(registration.getUrlPatterns()).contains("/*");
                    assertThat(registration.getOrder())
                            .isEqualTo(FilterRegistrationBean.HIGHEST_PRECEDENCE);
                });
    }

    @Test
    void respectsExplicitOptOut() {
        contextRunner
                .withPropertyValues("xss.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(FilterRegistrationBean.class));
    }

    @Test
    void registersWhenExplicitlyEnabled() {
        contextRunner
                .withPropertyValues("xss.enabled=true")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(FilterRegistrationBean.class);
                            assertThat(context.getBean(FilterRegistrationBean.class).getFilter())
                                    .isInstanceOf(XssFilter.class);
                        });
    }

    @Test
    void backsOffWhenAnotherRegistrationAlreadyExists() {
        contextRunner
                .withUserConfiguration(ExistingRegistration.class)
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(FilterRegistrationBean.class);
                            assertThat(context.getBean("xssFilterRegistration"))
                                    .isSameAs(ExistingRegistration.USER_BEAN);
                        });
    }

    @Configuration
    static class ExistingRegistration {

        static final FilterRegistrationBean<XssFilter> USER_BEAN =
                new FilterRegistrationBean<>(new XssFilter());

        @Bean(name = "xssFilterRegistration")
        FilterRegistrationBean<XssFilter> xssFilterRegistration() {
            return USER_BEAN;
        }
    }
}
